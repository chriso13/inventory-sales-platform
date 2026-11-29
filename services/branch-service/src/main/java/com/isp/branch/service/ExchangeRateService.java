package com.isp.branch.service;

import com.isp.common.audit.CurrentActor;
import com.isp.common.web.BusinessException;
import com.isp.messaging.audit.AuditClient;
import com.isp.messaging.audit.AuditEvent;
import com.isp.branch.domain.ExchangeRate;
import com.isp.branch.repo.ExchangeRateRepository;
import com.isp.branch.web.Dtos.ConversionDto;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Manual, dated exchange rates. A rate stays in force until a later one is entered. */
@Service
public class ExchangeRateService {

    private final ExchangeRateRepository rates;
    private final AuditClient audit;

    public ExchangeRateService(ExchangeRateRepository rates, AuditClient audit) {
        this.rates = rates;
        this.audit = audit;
    }

    private void audit(String action, ExchangeRate r, String summary, Map<String, Object> before, Map<String, Object> after) {
        CurrentActor a = CurrentActor.get();
        audit.record(AuditEvent.builder("SETTINGS", action)
                .entity("EXCHANGE_RATE", r.getId(), r.getFromCurrency() + "/" + r.getToCurrency())
                .actor(a.userId(), a.name())
                .branch(a.branchId())
                .ip(a.ip())
                .correlation(a.correlationId())
                .sensitivity(AuditEvent.FINANCIAL)
                .summary(summary)
                .before(before)
                .after(after)
                .build());
    }

    private static Map<String, Object> rateMap(ExchangeRate r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("rate", r.getRate());
        m.put("effectiveDate", String.valueOf(r.getEffectiveDate()));
        return m;
    }

    @Transactional(readOnly = true)
    public List<ExchangeRate> list() {
        return rates.findAllByOrderByEffectiveDateDescFromCurrencyAsc();
    }

    /** One rate per currency pair and date; entering it again for the same date replaces it. */
    @Transactional
    public ExchangeRate save(String from, String to, BigDecimal rate, LocalDate date, Actor actor) {
        String f = BranchService.currency(from);
        String t = BranchService.currency(to);
        if (f.equals(t)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "error.same_currency");
        }
        ExchangeRate r = rates.findByFromCurrencyAndToCurrencyAndEffectiveDate(f, t, date).orElseGet(() -> {
            ExchangeRate n = new ExchangeRate();
            n.setId(UUID.randomUUID());
            n.setFromCurrency(f);
            n.setToCurrency(t);
            n.setEffectiveDate(date);
            return n;
        });
        boolean existed = r.getRate() != null;
        Map<String, Object> before = existed ? rateMap(r) : null;
        r.setRate(rate);
        r.setCreatedBy(actor.name());
        ExchangeRate saved = rates.save(r);
        audit(existed ? "UPDATE" : "CREATE", saved, "Exchange rate " + f + " to " + t + " set to " + rate
                + " from " + date, before, rateMap(saved));
        return saved;
    }

    @Transactional
    public void delete(UUID id) {
        ExchangeRate r = rates.findById(id)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "error.rate_not_found"));
        audit("DELETE", r, "Exchange rate " + r.getFromCurrency() + " to " + r.getToCurrency() + " from "
                + r.getEffectiveDate() + " deleted", rateMap(r), null);
        rates.deleteById(id);
    }

    /** Rate to multiply an amount in {@code from} by to get {@code to}, on a date. Uses the inverse of the opposite pair if needed. */
    @Transactional(readOnly = true)
    public ConversionDto rate(String from, String to, LocalDate date) {
        String f = BranchService.currency(from);
        String t = BranchService.currency(to);
        if (f.equals(t)) {
            return new ConversionDto(f, t, date, BigDecimal.ONE, false);
        }
        var direct = rates.findFirstByFromCurrencyAndToCurrencyAndEffectiveDateLessThanEqualOrderByEffectiveDateDesc(f, t, date);
        if (direct.isPresent()) {
            return new ConversionDto(f, t, date, direct.get().getRate(), false);
        }
        var inverse = rates.findFirstByFromCurrencyAndToCurrencyAndEffectiveDateLessThanEqualOrderByEffectiveDateDesc(t, f, date);
        if (inverse.isPresent()) {
            return new ConversionDto(f, t, date,
                    BigDecimal.ONE.divide(inverse.get().getRate(), 8, RoundingMode.HALF_UP), true);
        }
        throw new BusinessException(HttpStatus.NOT_FOUND, "error.rate_missing", f, t, date);
    }
}
