package com.isp.branch.service;

import com.isp.common.audit.CurrentActor;
import com.isp.common.web.BusinessException;
import com.isp.messaging.audit.AuditClient;
import com.isp.messaging.audit.AuditEvent;
import com.isp.messaging.EventTopics;
import com.isp.messaging.EventTypes;
import com.isp.messaging.OutboxService;
import com.isp.messaging.events.Contracts.BranchEvent;
import com.isp.messaging.events.Contracts.BusinessSettingsEvent;
import com.isp.branch.domain.Branch;
import com.isp.branch.domain.Business;
import com.isp.branch.domain.BusinessMode;
import com.isp.branch.repo.BranchRepository;
import com.isp.branch.repo.BusinessRepository;
import com.isp.branch.web.Dtos.BranchRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Currency;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Business settings and branches. Every change is published through the outbox. */
@Service
public class BranchService {

    private final BusinessRepository business;
    private final BranchRepository branches;
    private final OutboxService outbox;
    private final AuditClient audit;

    public BranchService(BusinessRepository business, BranchRepository branches, OutboxService outbox,
                         AuditClient audit) {
        this.business = business;
        this.branches = branches;
        this.outbox = outbox;
        this.audit = audit;
    }

    private void audit(String module, String action, String entityType, Object entityId, String label, String summary,
                       Map<String, Object> before, Map<String, Object> after, UUID branchId) {
        CurrentActor a = CurrentActor.get();
        audit.record(AuditEvent.builder(module, action)
                .entity(entityType, entityId, label)
                .actor(a.userId(), a.name())
                .branch(branchId != null ? branchId : a.branchId())
                .ip(a.ip())
                .correlation(a.correlationId())
                .summary(summary)
                .before(before)
                .after(after)
                .build());
    }

    private static Map<String, Object> settings(Business b) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", b.getName());
        m.put("mode", b.getMode().name());
        m.put("multiBranch", b.isMultiBranch());
        m.put("defaultCurrency", b.getDefaultCurrency());
        return m;
    }

    private static Map<String, Object> details(Branch b) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", b.getCode());
        m.put("name", b.getName());
        m.put("address", b.getAddress());
        m.put("phone", b.getPhone());
        m.put("currency", b.getCurrency());
        m.put("active", b.isActive());
        return m;
    }

    /** ISO 4217 check; returns the upper-case code. */
    public static String currency(String code) {
        try {
            return Currency.getInstance(code.trim().toUpperCase(Locale.ROOT)).getCurrencyCode();
        } catch (IllegalArgumentException e) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "error.invalid_currency", code);
        }
    }

    @Transactional(readOnly = true)
    public Business business() {
        return business.findById(Business.ID).orElseThrow();
    }

    @Transactional
    public Business updateBusiness(String name, BusinessMode mode, boolean multiBranch, String defaultCurrency,
                                   Actor actor) {
        Business b = business();
        if (!multiBranch && branches.countByActiveTrue() > 1) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.multi_branch_needed");
        }
        Map<String, Object> before = settings(b);
        b.setName(name.trim());
        b.setMode(mode);
        b.setMultiBranch(multiBranch);
        b.setDefaultCurrency(currency(defaultCurrency));
        b.setUpdatedBy(actor.name());
        b.setUpdatedAt(Instant.now());
        business.save(b);
        audit("SETTINGS", "UPDATE", "BUSINESS", 1, b.getName(), "Business settings changed", before, settings(b), null);
        outbox.publish(EventTopics.BRANCH, "business", EventTypes.BUSINESS_SETTINGS_UPDATED,
                new BusinessSettingsEvent(b.getName(), b.getMode().name(), b.isMultiBranch(),
                        b.getDefaultCurrency(), Instant.now()));
        return b;
    }

    // ---- branches
    @Transactional(readOnly = true)
    public List<Branch> branches() {
        return branches.findAllByOrderByMainDescNameAsc();
    }

    @Transactional
    public Branch createBranch(BranchRequest r) {
        if (branches.existsByCodeIgnoreCase(r.code().trim())) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.branch_code_exists", r.code());
        }
        Branch b = new Branch();
        b.setId(UUID.randomUUID());
        apply(b, r);
        branches.save(b);
        audit("BRANCH", "CREATE", "BRANCH", b.getId(), b.getName(), "Branch " + b.getName() + " created",
                null, details(b), b.getId());
        publish(EventTypes.BRANCH_CREATED, b);
        return b;
    }

    @Transactional
    public Branch updateBranch(UUID id, BranchRequest r) {
        Branch b = branch(id);
        if (branches.existsByCodeIgnoreCaseAndIdNot(r.code().trim(), id)) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.branch_code_exists", r.code());
        }
        boolean active = r.active() == null || r.active();
        if (!active && b.isMain()) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.main_branch_cannot_deactivate");
        }
        Map<String, Object> before = details(b);
        apply(b, r);
        b.setActive(active);
        branches.save(b);
        Map<String, Object> after = details(b);
        if (!before.equals(after)) {
            audit("BRANCH", before.get("active").equals(after.get("active")) ? "UPDATE"
                            : (active ? "ACTIVATE" : "DEACTIVATE"),
                    "BRANCH", b.getId(), b.getName(), "Branch " + b.getName() + " updated", before, after, b.getId());
        }
        publish(EventTypes.BRANCH_UPDATED, b);
        return b;
    }

    private void apply(Branch b, BranchRequest r) {
        b.setCode(r.code().trim().toUpperCase(Locale.ROOT));
        b.setName(r.name().trim());
        b.setAddress(r.address());
        b.setPhone(r.phone());
        b.setCurrency(currency(r.currency()));
    }

    private Branch branch(UUID id) {
        return branches.findById(id).orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "error.branch_not_found"));
    }

    private void publish(String type, Branch b) {
        outbox.publish(EventTopics.BRANCH, b.getId().toString(), type,
                new BranchEvent(b.getId(), b.getCode(), b.getName(), b.getCurrency(), b.isMain(), b.isActive(),
                        Instant.now()));
    }
}
