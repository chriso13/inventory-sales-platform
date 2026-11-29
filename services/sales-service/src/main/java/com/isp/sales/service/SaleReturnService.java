package com.isp.sales.service;

import com.isp.common.web.BusinessException;
import com.isp.messaging.audit.AuditEvent;
import com.isp.sales.audit.Auditor;
import com.isp.sales.domain.ReturnLine;
import com.isp.sales.domain.ReturnStatus;
import com.isp.sales.domain.Sale;
import com.isp.sales.domain.SaleLine;
import com.isp.sales.domain.SaleReturn;
import com.isp.sales.domain.SaleStatus;
import com.isp.sales.repo.SaleRepository;
import com.isp.sales.repo.SaleReturnRepository;
import com.isp.sales.web.Dtos.ReturnDto;
import com.isp.sales.web.Dtos.ReturnRequest;
import com.isp.messaging.EventTopics;
import com.isp.messaging.EventTypes;
import com.isp.messaging.OutboxService;
import com.isp.messaging.events.Contracts.RefundRequested;
import com.isp.messaging.events.Contracts.SaleCompletedLine;
import com.isp.messaging.events.Contracts.SaleReturned;
import com.isp.messaging.events.Contracts.StockLine;
import com.isp.messaging.events.Contracts.StockReturnRequested;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Customer brings goods back. In one transaction: lines are marked returned, a return record is created, inventory is
 * asked to restock and payment-service is asked to refund. Refund results come back later (RefundCompleted/Failed).
 */
@Service
public class SaleReturnService {

    private static final Logger log = LoggerFactory.getLogger(SaleReturnService.class);

    private final SaleRepository sales;
    private final SaleReturnRepository returns;
    private final OutboxService outbox;
    private final Auditor auditor;

    public SaleReturnService(SaleRepository sales, SaleReturnRepository returns, OutboxService outbox,
                             Auditor auditor) {
        this.sales = sales;
        this.returns = returns;
        this.outbox = outbox;
        this.auditor = auditor;
    }

    private void auditReturn(UUID saleId, UUID returnId, String action, String outcome, String summary, String reason,
                             java.util.Map<String, Object> after) {
        var sale = sales.findById(saleId).orElse(null);
        var b = auditor.line("SALES", action).entity("RETURN", returnId, sale == null ? null : sale.getSaleNumber())
                .correlation(saleId.toString()).outcome(outcome).summary(summary).reason(reason).after(after);
        if (sale != null) {
            b.branch(sale.getBranchId());
        }
        auditor.save(b);
    }

    @Transactional
    public ReturnDto create(UUID saleId, ReturnRequest req, String userId, String userName, UUID branchFilter) {
        Sale sale = sales.lockById(saleId)
                .filter(s -> branchFilter == null || branchFilter.equals(s.getBranchId()))
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "error.sale_not_found"));
        if (sale.getStatus() != SaleStatus.COMPLETED) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.sale_not_returnable", sale.getStatus().name());
        }
        Map<String, Integer> wanted = new LinkedHashMap<>();       // key = productId:unit
        req.items().forEach(i -> wanted.merge(key(i.productId(), i.forCases() ? "CASE" : "UNIT"), i.quantity(),
                Integer::sum));
        for (String k : wanted.keySet()) {
            if (sale.getLines().stream().noneMatch(l -> key(l.getProductId(), l.getUnit()).equals(k))) {
                throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "error.return_item_invalid",
                        k.substring(0, k.indexOf(':')));
            }
        }

        BigDecimal gross = BigDecimal.ZERO;
        boolean everything = true;
        SaleReturn ret = new SaleReturn();
        for (SaleLine line : sale.getLines()) {
            int qty = wanted.getOrDefault(key(line.getProductId(), line.getUnit()), 0);
            if (qty > line.getQuantity() - line.getReturnedQuantity()) {
                throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "error.return_quantity_exceeded",
                        line.getSku(), line.getQuantity() - line.getReturnedQuantity());
            }
            if (qty > 0) {
                gross = gross.add(line.getUnitPrice().multiply(BigDecimal.valueOf(qty)));
                line.setReturnedQuantity(line.getReturnedQuantity() + qty);
                ret.getLines().add(new ReturnLine(line.getProductId(), qty, line.getUnit()));
            }
            if (line.getReturnedQuantity() < line.getQuantity()) {
                everything = false;
            }
        }

        BigDecimal amount = SaleCalculator.refundAmount(sale.getSubtotal(), sale.getTotal(), gross,
                sale.getRefundedAmount(), everything);
        ret.setSaleId(saleId);
        ret.setAmount(amount);
        ret.setReason(req.reason());
        ret.setCreatedBy(userId);
        ret.setCreatedByName(userName);
        sale.setRefundedAmount(sale.getRefundedAmount().add(amount));
        if (amount.signum() == 0) {
            ret.setStatus(ReturnStatus.REFUNDED);                  // nothing was paid (free sale): nothing to refund
        }
        returns.saveAndFlush(ret);

        List<StockLine> stockLines = ret.getLines().stream()
                .map(l -> new StockLine(l.getProductId(), l.getQuantity(), l.getUnit())).toList();
        outbox.publish(EventTopics.SALES, saleId.toString(), EventTypes.STOCK_RETURN_REQUESTED,
                new StockReturnRequested(saleId, sale.getBranchId(), ret.getId(), stockLines));
        // for reporting: revenue without tax and the cost of the goods that came back
        BigDecimal revenueExTax = sale.getTotal().signum() == 0 ? BigDecimal.ZERO.setScale(2)
                : amount.multiply(sale.getSubtotal().subtract(sale.getDiscountAmount()))
                        .divide(sale.getTotal(), 2, RoundingMode.HALF_UP);
        List<SaleCompletedLine> returnedLines = sale.getLines().stream()
                .filter(l -> wanted.getOrDefault(key(l.getProductId(), l.getUnit()), 0) > 0)
                .map(l -> new SaleCompletedLine(l.getProductId(), l.getSku(), l.getProductName(),
                        wanted.get(key(l.getProductId(), l.getUnit())), l.getUnitPrice(), l.getUnitCost(),
                        l.getUnit()))
                .toList();
        outbox.publish(EventTopics.SALES, saleId.toString(), EventTypes.SALE_RETURNED,
                new SaleReturned(saleId, sale.getSaleNumber(), ret.getId(), amount, revenueExTax, Instant.now(),
                        returnedLines, sale.getBranchId()));
        if (amount.signum() > 0) {
            outbox.publish(EventTopics.SALES, saleId.toString(), EventTypes.REFUND_REQUESTED,
                    new RefundRequested(saleId, ret.getId(), amount, req.reason(), sale.isOnCredit(),
                            sale.getBranchId()));
        }
        auditReturn(saleId, ret.getId(), "RETURN", AuditEvent.SUCCESS, "Return on sale " + sale.getSaleNumber()
                + ", refund " + amount, req.reason(), Auditor.map("refundAmount", amount,
                "items", ret.getLines().size(), "fullReturn", everything));
        return ReturnDto.from(ret);
    }

    private static String key(UUID productId, String unit) {
        return productId + ":" + (unit == null ? "UNIT" : unit);
    }

    @Transactional(readOnly = true)
    public List<ReturnDto> list(UUID saleId, UUID branchFilter) {
        sales.findById(saleId).filter(s -> branchFilter == null || branchFilter.equals(s.getBranchId()))
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "error.sale_not_found"));
        return returns.findBySaleIdOrderByCreatedAt(saleId).stream().map(ReturnDto::from).toList();
    }

    @Transactional
    public void onRefundCompleted(UUID returnId) {
        returns.findById(returnId).ifPresent(r -> {
            if (r.getStatus() == ReturnStatus.REFUND_PENDING) {
                r.setStatus(ReturnStatus.REFUNDED);
                auditReturn(r.getSaleId(), returnId, "REFUND_COMPLETED", AuditEvent.SUCCESS,
                        "Refund of " + r.getAmount() + " completed", null, Auditor.map("amount", r.getAmount()));
            }
        });
    }

    @Transactional
    public void onRefundFailed(UUID returnId, String reason) {
        returns.findById(returnId).ifPresent(r -> {
            if (r.getStatus() == ReturnStatus.REFUND_PENDING) {
                r.setStatus(ReturnStatus.REFUND_FAILED);
                r.setFailureReason(reason);
                log.error("Refund for return {} failed ({}): manual follow-up needed", returnId, reason);
                auditReturn(r.getSaleId(), returnId, "REFUND_FAILED", AuditEvent.FAILURE,
                        "Refund of " + r.getAmount() + " failed: manual follow-up needed", reason,
                        Auditor.map("amount", r.getAmount()));
            }
        });
    }
}
