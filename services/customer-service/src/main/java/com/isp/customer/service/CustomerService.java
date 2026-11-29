package com.isp.customer.service;

import com.isp.common.web.BusinessException;
import com.isp.customer.audit.Auditor;
import com.isp.customer.domain.Customer;
import com.isp.customer.repo.CustomerRepository;
import com.isp.messaging.EventTopics;
import com.isp.messaging.EventTypes;
import com.isp.messaging.OutboxService;
import com.isp.messaging.audit.AuditEvent;
import com.isp.messaging.events.Contracts.CustomerSnapshot;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
public class CustomerService {

    private final CustomerRepository customers;
    private final OutboxService outbox;
    private final JdbcTemplate jdbc;
    private final Auditor auditor;

    public CustomerService(CustomerRepository customers, OutboxService outbox, JdbcTemplate jdbc,
                           Auditor auditor) {
        this.customers = customers;
        this.outbox = outbox;
        this.jdbc = jdbc;
        this.auditor = auditor;
    }

    @Transactional(readOnly = true)
    public Page<Customer> search(String q, Boolean active, Pageable pageable) {
        Specification<Customer> spec = (r, query, cb) -> cb.conjunction();
        if (q != null && !q.isBlank()) {
            String like = "%" + q.trim().toLowerCase(Locale.ROOT) + "%";
            spec = spec.and((r, query, cb) -> cb.or(
                    cb.like(cb.lower(r.get("customerNumber")), like),
                    cb.like(cb.lower(cb.coalesce(r.<String>get("firstName"), "")), like),
                    cb.like(cb.lower(cb.coalesce(r.<String>get("lastName"), "")), like),
                    cb.like(cb.lower(cb.coalesce(r.<String>get("companyName"), "")), like),
                    cb.like(cb.lower(cb.coalesce(r.<String>get("email"), "")), like),
                    cb.like(cb.coalesce(r.<String>get("phone"), ""), like)));
        }
        if (active != null) {
            spec = spec.and((r, query, cb) -> cb.equal(r.get("active"), active));
        }
        return customers.findAll(spec, pageable);
    }

    @Transactional(readOnly = true)
    public Customer get(UUID id) {
        return customers.findById(id)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "error.customer_not_found"));
    }

    @Transactional
    public Customer create(Customer c) {
        normalize(c);
        validateName(c);
        if (c.getEmail() != null && customers.existsByEmailIgnoreCase(c.getEmail())) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.customer_email_taken");
        }
        long n = jdbc.queryForObject("select nextval('customer_number_seq')", Long.class);
        c.setCustomerNumber(String.format("C-%06d", n));
        customers.saveAndFlush(c);
        publish(c, EventTypes.CUSTOMER_CREATED);
        audit("CREATE", c, "Customer " + c.getCustomerNumber() + " created", null, snap(c));
        return c;
    }

    @Transactional
    public Customer update(UUID id, Customer changes) {
        Customer c = get(id);
        Map<String, Object> before = snap(c);
        normalize(changes);
        validateName(changes);
        if (changes.getEmail() != null && customers.existsByEmailIgnoreCaseAndIdNot(changes.getEmail(), id)) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.customer_email_taken");
        }
        c.setType(changes.getType());
        c.setFirstName(changes.getFirstName());
        c.setLastName(changes.getLastName());
        c.setCompanyName(changes.getCompanyName());
        c.setEmail(changes.getEmail());
        c.setPhone(changes.getPhone());
        c.setAddressLine(changes.getAddressLine());
        c.setCity(changes.getCity());
        c.setState(changes.getState());
        c.setPostalCode(changes.getPostalCode());
        c.setCountry(changes.getCountry());
        c.setNotes(changes.getNotes());
        c.setPriceLevel(changes.getPriceLevel());
        customers.saveAndFlush(c);
        publish(c, EventTypes.CUSTOMER_UPDATED);
        Map<String, Object> after = snap(c);
        audit("UPDATE", c, "Customer " + c.getCustomerNumber() + " changed", before, after);
        if (!String.valueOf(before.get("priceLevel")).equals(String.valueOf(after.get("priceLevel")))) {
            auditor.save(auditor.line("CUSTOMER", "PRICE_LEVEL_CHANGED").entity("CUSTOMER", c.getId(), c.getCustomerNumber())
                    .sensitivity(AuditEvent.FINANCIAL).summary("Price level of " + c.getCustomerNumber() + " changed")
                    .before(Auditor.map("priceLevel", before.get("priceLevel")))
                    .after(Auditor.map("priceLevel", after.get("priceLevel"))));
        }
        return c;
    }

    /** Customers are never hard-deleted (sales history references them): deactivate instead. */
    @Transactional
    public Customer setActive(UUID id, boolean active) {
        Customer c = get(id);
        boolean was = c.isActive();
        c.setActive(active);
        customers.saveAndFlush(c);
        publish(c, EventTypes.CUSTOMER_UPDATED);
        auditor.save(auditor.line("CUSTOMER", active ? "ACTIVATED" : "DEACTIVATED")
                .entity("CUSTOMER", c.getId(), c.getCustomerNumber())
                .summary("Customer " + c.getCustomerNumber() + (active ? " reactivated" : " deactivated"))
                .before(Auditor.map("active", was)).after(Auditor.map("active", active)));
        return c;
    }

    /** Only fields that help to explain a change. Contact details are listed as changed/unchanged, not copied. */
    private static Map<String, Object> snap(Customer c) {
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("name", c.displayName());
        m.put("type", c.getType() == null ? null : c.getType().name());
        m.put("priceLevel", c.getPriceLevel() == null ? null : c.getPriceLevel().name());
        m.put("active", c.isActive());
        m.put("email", mask(c.getEmail()));
        m.put("phone", mask(c.getPhone()));
        m.put("city", c.getCity());
        m.put("country", c.getCountry());
        return m;
    }

    /** Keeps the audit trail useful without storing a second copy of the full contact details. */
    private static String mask(String v) {
        if (v == null || v.length() < 4) {
            return v;
        }
        return v.substring(0, 2) + "***" + v.substring(v.length() - 2);
    }

    private void audit(String action, Customer c, String summary, Map<String, Object> before,
                       Map<String, Object> after) {
        auditor.save(auditor.line("CUSTOMER", action).entity("CUSTOMER", c.getId(), c.getCustomerNumber())
                .outcome(AuditEvent.SUCCESS).summary(summary).before(before).after(after));
    }

    private void publish(Customer c, String type) {
        outbox.publish(EventTopics.CUSTOMER, c.getId().toString(), type,
                new CustomerSnapshot(c.getId(), c.getCustomerNumber(), c.displayName(), c.getEmail(), c.getPhone(),
                        c.isActive(), c.getPriceLevel().name()));
    }

    private static void normalize(Customer c) {
        c.setFirstName(blankToNull(c.getFirstName()));
        c.setLastName(blankToNull(c.getLastName()));
        c.setCompanyName(blankToNull(c.getCompanyName()));
        c.setEmail(c.getEmail() == null || c.getEmail().isBlank() ? null : c.getEmail().trim().toLowerCase(Locale.ROOT));
        c.setPhone(blankToNull(c.getPhone()));
    }

    private static void validateName(Customer c) {
        boolean person = c.getFirstName() != null && c.getLastName() != null;
        boolean company = c.getCompanyName() != null;
        if (!person && !company) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "error.customer_name_required");
        }
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
