package com.isp.purchasing.service;

import com.isp.common.web.BusinessException;
import com.isp.messaging.EventTopics;
import com.isp.messaging.EventTypes;
import com.isp.messaging.OutboxService;
import com.isp.messaging.audit.AuditEvent;
import com.isp.purchasing.audit.Auditor;
import com.isp.messaging.events.Contracts.SupplierEvent;
import com.isp.purchasing.domain.Supplier;
import com.isp.purchasing.repo.SupplierRepository;
import com.isp.purchasing.web.Dtos.SupplierDto;
import com.isp.purchasing.web.Dtos.SupplierRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Suppliers. Every change is published so product-service keeps its supplier link up to date. */
@Service
public class SupplierService {

    private final SupplierRepository suppliers;
    private final OutboxService outbox;
    private final Auditor auditor;

    public SupplierService(SupplierRepository suppliers, OutboxService outbox, Auditor auditor) {
        this.suppliers = suppliers;
        this.outbox = outbox;
        this.auditor = auditor;
    }

    @Transactional(readOnly = true)
    public List<SupplierDto> list() {
        return suppliers.findAll(Sort.by("name")).stream().map(SupplierDto::from).toList();
    }

    @Transactional(readOnly = true)
    public SupplierDto get(UUID id) {
        return SupplierDto.from(find(id));
    }

    @Transactional
    public SupplierDto create(SupplierRequest r) {
        if (suppliers.existsByNameIgnoreCase(r.name().trim())) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.conflict.supplier");
        }
        Supplier s = new Supplier();
        apply(s, r);
        suppliers.save(s);
        publish(EventTypes.SUPPLIER_UPSERTED, s);
        audit("CREATE", s, "Supplier " + s.getName() + " created", null, snapshot(s));
        return SupplierDto.from(s);
    }

    @Transactional
    public SupplierDto update(UUID id, SupplierRequest r) {
        Supplier s = find(id);
        if (suppliers.existsByNameIgnoreCaseAndIdNot(r.name().trim(), id)) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.conflict.supplier");
        }
        Map<String, Object> before = snapshot(s);
        apply(s, r);
        publish(EventTypes.SUPPLIER_UPSERTED, s);
        audit("UPDATE", s, "Supplier " + s.getName() + " changed", before, snapshot(s));
        return SupplierDto.from(s);
    }

    /** Purchase orders (14b) will block deleting a supplier that has orders; a supplier can always be made inactive. */
    @Transactional
    public void delete(UUID id) {
        Supplier s = find(id);
        suppliers.delete(s);
        publish(EventTypes.SUPPLIER_DELETED, s);
        audit("DELETE", s, "Supplier " + s.getName() + " deleted", snapshot(s), null);
    }

    /** One-time import of the suppliers that lived in product-service (same ids, so product links keep working). */
    @Transactional
    public int importExisting(List<SupplierEvent> existing) {
        int n = 0;
        for (SupplierEvent e : existing) {
            if (suppliers.existsById(e.supplierId()) || suppliers.existsByNameIgnoreCase(e.name())) {
                continue;
            }
            Supplier s = new Supplier();
            s.setId(e.supplierId());
            s.setName(e.name());
            s.setContactName(e.contactName());
            s.setEmail(e.email());
            s.setPhone(e.phone());
            s.setAddress(e.address());
            s.setActive(e.active());
            suppliers.save(s);
            n++;
        }
        return n;
    }

    @Transactional(readOnly = true)
    public Supplier find(UUID id) {
        return suppliers.findById(id).orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "error.not_found"));
    }

    private void apply(Supplier s, SupplierRequest r) {
        s.setName(r.name().trim());
        s.setContactName(r.contactName());
        s.setEmail(r.email());
        s.setPhone(r.phone());
        s.setAddress(r.address());
        s.setTaxId(blankToNull(r.taxId()));
        String cur = blankToNull(r.currency());
        s.setCurrency(cur == null ? null : cur.toUpperCase(Locale.ROOT));
        s.setPaymentTermsDays(r.paymentTermsDays() == null ? 30 : r.paymentTermsDays());
        s.setNotes(blankToNull(r.notes()));
        if (r.active() != null) {
            s.setActive(r.active());
        }
        s.setUpdatedAt(Instant.now());
    }

    private static String blankToNull(String v) {
        return v == null || v.isBlank() ? null : v.trim();
    }

    private static Map<String, Object> snapshot(Supplier s) {
        return Auditor.map("name", s.getName(), "currency", s.getCurrency(), "paymentTermsDays",
                s.getPaymentTermsDays(), "taxId", s.getTaxId(), "active", s.isActive());
    }

    private void audit(String action, Supplier s, String summary, Map<String, Object> before,
                       Map<String, Object> after) {
        auditor.save(auditor.line("PURCHASING", action).entity("SUPPLIER", s.getId(), s.getName())
                .outcome(AuditEvent.SUCCESS).summary(summary).before(before).after(after));
    }

    private void publish(String type, Supplier s) {
        outbox.publish(EventTopics.PURCHASING, s.getId().toString(), type,
                new SupplierEvent(s.getId(), s.getName(), s.getContactName(), s.getEmail(), s.getPhone(),
                        s.getAddress(), s.isActive(), Instant.now()));
    }
}
