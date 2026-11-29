package com.isp.payment.service;

import com.isp.common.web.BusinessException;
import com.isp.payment.audit.Auditor;
import com.isp.messaging.EventTopics;
import com.isp.messaging.EventTypes;
import com.isp.messaging.OutboxService;
import com.isp.messaging.events.Contracts.RegisterShiftEvent;
import com.isp.payment.domain.CashMovement;
import com.isp.payment.domain.MovementType;
import com.isp.payment.domain.Register;
import com.isp.payment.domain.RegisterSettings;
import com.isp.payment.domain.RegisterShift;
import com.isp.payment.domain.ShiftStatus;
import com.isp.payment.repo.CashMovementRepository;
import com.isp.payment.repo.RegisterRepository;
import com.isp.payment.repo.RegisterSettingsRepository;
import com.isp.payment.repo.RegisterShiftRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Cash register shifts of a branch. Cash taken and handed back by the payment flow is tagged with the cashier's
 * open shift; the expected cash of a shift is its opening float plus cash sales, minus cash refunds, plus paid-in,
 * minus paid-out. The branch always comes from the token.
 */
@Service
public class CashRegisterService {

    /** Who is acting. manager = may manage registers, review, and close any shift of the branch. */
    public record Actor(String id, String name, UUID branchId, boolean manager) { }

    /** The money of a shift. {@code expected} is opening + sales - refunds + paid-in - paid-out. */
    public record Totals(BigDecimal cashSales, BigDecimal cashRefunds, BigDecimal paidIn, BigDecimal paidOut,
                         BigDecimal expected) { }

    private final RegisterRepository registers;
    private final RegisterShiftRepository shifts;
    private final CashMovementRepository movements;
    private final RegisterSettingsRepository settings;
    private final OutboxService outbox;
    private final Auditor auditor;
    private final JdbcTemplate jdbc;

    public CashRegisterService(RegisterRepository registers, RegisterShiftRepository shifts,
                               CashMovementRepository movements, RegisterSettingsRepository settings,
                               OutboxService outbox, JdbcTemplate jdbc, Auditor auditor) {
        this.registers = registers;
        this.shifts = shifts;
        this.movements = movements;
        this.settings = settings;
        this.outbox = outbox;
        this.jdbc = jdbc;
        this.auditor = auditor;
    }

    private void audit(String action, String entityType, Object id, String label, UUID branch, String summary,
                       String reason, java.util.Map<String, Object> before, java.util.Map<String, Object> after) {
        auditor.save(auditor.line("REGISTER", action).entity(entityType, id, label).branch(branch)
                .summary(summary).reason(reason).before(before).after(after));
    }

    // ------------------------------------------------------------------ registers and settings
    @Transactional(readOnly = true)
    public List<Register> registers(UUID branchFilter) {
        return registers.forBranch(branchFilter);
    }

    @Transactional
    public Register createRegister(String name, Actor actor) {
        UUID branch = requireBranch(actor);
        String n = name.trim();
        if (registers.existsByBranchIdAndNameIgnoreCase(branch, n)) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.register_name_taken");
        }
        Register r = new Register();
        r.setBranchId(branch);
        r.setName(n);
        Register saved = registers.save(r);
        audit("REGISTER_CREATED", "REGISTER", saved.getId(), n, branch, "Register " + n + " created", null, null,
                Auditor.map("name", n));
        return saved;
    }

    @Transactional
    public Register updateRegister(UUID id, String name, Boolean active, Actor actor) {
        UUID branch = requireBranch(actor);
        Register r = registers.findById(id).filter(x -> x.getBranchId().equals(branch))
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "error.register_not_found"));
        java.util.Map<String, Object> before = Auditor.map("name", r.getName(), "active", r.isActive());
        if (name != null && !name.isBlank() && !name.trim().equalsIgnoreCase(r.getName())) {
            if (registers.existsByBranchIdAndNameIgnoreCase(branch, name.trim())) {
                throw new BusinessException(HttpStatus.CONFLICT, "error.register_name_taken");
            }
            r.setName(name.trim());
        } else if (name != null && !name.isBlank()) {
            r.setName(name.trim());
        }
        if (active != null) {
            r.setActive(active);
        }
        java.util.Map<String, Object> after = Auditor.map("name", r.getName(), "active", r.isActive());
        if (!before.equals(after)) {
            audit("REGISTER_UPDATED", "REGISTER", r.getId(), r.getName(), branch, "Register " + r.getName() + " updated",
                    null, before, after);
        }
        return r;
    }

    @Transactional(readOnly = true)
    public RegisterSettings settings() {
        return settings.findById((short) 1).orElseThrow();
    }

    @Transactional
    public RegisterSettings updateSettings(boolean requireShiftForCash, BigDecimal tolerance) {
        RegisterSettings s = settings();
        java.util.Map<String, Object> before = Auditor.map("requireShiftForCash", s.isRequireShiftForCash(),
                "varianceTolerance", s.getVarianceTolerance());
        s.setRequireShiftForCash(requireShiftForCash);
        s.setVarianceTolerance(tolerance.setScale(2, RoundingMode.HALF_UP));
        audit("SETTINGS_CHANGED", "REGISTER_SETTINGS", 1, null, null, "Cash register settings changed", null, before,
                Auditor.map("requireShiftForCash", s.isRequireShiftForCash(), "varianceTolerance", s.getVarianceTolerance()));
        return s;
    }

    // ------------------------------------------------------------------ reads
    @Transactional(readOnly = true)
    public Page<RegisterShift> search(UUID branchFilter, ShiftStatus status, boolean needsReview, Pageable pageable) {
        return shifts.search(branchFilter, status, needsReview, pageable);
    }

    @Transactional(readOnly = true)
    public Optional<RegisterShift> current(String userId) {
        return shifts.findFirstByOpenedByAndStatus(userId, ShiftStatus.OPEN);
    }

    @Transactional(readOnly = true)
    public RegisterShift get(UUID id, UUID branchFilter) {
        RegisterShift s = shifts.findById(id).orElseThrow(CashRegisterService::shiftNotFound);
        if (branchFilter != null && !branchFilter.equals(s.getBranchId())) {
            throw shiftNotFound();
        }
        return s;
    }

    @Transactional(readOnly = true)
    public List<CashMovement> movementsOf(UUID shiftId) {
        return movements.findByShiftIdOrderByCreatedAtAsc(shiftId);
    }

    @Transactional(readOnly = true)
    public Totals totals(RegisterShift s) {
        BigDecimal sales = sum("select coalesce(sum(amount),0) from payments where shift_id = ? and method = 'CASH' "
                + "and status in ('SUCCEEDED','PARTIALLY_REFUNDED','REFUNDED')", s.getId());
        BigDecimal refunds = sum("select coalesce(sum(amount),0) from payment_refunds where shift_id = ?", s.getId());
        BigDecimal in = sum("select coalesce(sum(amount),0) from cash_movements where shift_id = ? and type = 'PAID_IN'",
                s.getId());
        BigDecimal out = sum("select coalesce(sum(amount),0) from cash_movements where shift_id = ? and type = 'PAID_OUT'",
                s.getId());
        BigDecimal expected = s.getOpeningFloat().add(sales).subtract(refunds).add(in).subtract(out);
        return new Totals(sales, refunds, in, out, expected);
    }

    // ------------------------------------------------------------------ shift lifecycle
    @Transactional
    public RegisterShift open(UUID registerId, BigDecimal openingFloat, Actor actor) {
        UUID branch = requireBranch(actor);
        Register r = registers.findById(registerId).filter(x -> x.getBranchId().equals(branch))
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "error.register_not_found"));
        if (!r.isActive()) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.register_inactive");
        }
        if (shifts.findFirstByOpenedByAndStatus(actor.id(), ShiftStatus.OPEN).isPresent()) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.shift_already_open");
        }
        if (shifts.existsByRegisterIdAndStatus(r.getId(), ShiftStatus.OPEN)) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.register_busy");
        }
        RegisterShift s = new RegisterShift();
        s.setNumber("SH-" + String.format("%06d", jdbc.queryForObject("select nextval('shift_number_seq')", Long.class)));
        s.setRegisterId(r.getId());
        s.setRegisterName(r.getName());
        s.setBranchId(branch);
        s.setOpenedBy(actor.id());
        s.setOpenedByName(actor.name());
        s.setOpenedAt(Instant.now());
        s.setOpeningFloat(openingFloat.setScale(2, RoundingMode.HALF_UP));
        try {
            shifts.saveAndFlush(s);     // the partial unique indexes decide a race between two cashiers
        } catch (DataIntegrityViolationException e) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.register_busy");
        }
        publish(EventTypes.REGISTER_SHIFT_OPENED, s);
        audit("SHIFT_OPENED", "SHIFT", s.getId(), s.getNumber(), branch,
                "Shift " + s.getNumber() + " opened on " + r.getName() + " with a float of " + s.getOpeningFloat(),
                null, null, Auditor.map("openingFloat", s.getOpeningFloat(), "register", r.getName()));
        return s;
    }

    @Transactional
    public CashMovement addMovement(UUID shiftId, MovementType type, BigDecimal amount, String reason, Actor actor) {
        RegisterShift s = lockOpen(shiftId, actor);
        BigDecimal value = amount.setScale(2, RoundingMode.HALF_UP);
        if (type == MovementType.PAID_OUT) {
            BigDecimal expected = totals(s).expected();
            if (value.compareTo(expected) > 0) {
                throw new BusinessException(HttpStatus.CONFLICT, "error.paid_out_too_high", expected.toPlainString());
            }
        }
        CashMovement m = new CashMovement();
        m.setShiftId(s.getId());
        m.setType(type);
        m.setAmount(value);
        m.setReason(reason.trim());
        m.setCreatedBy(actor.id());
        m.setCreatedByName(actor.name());
        CashMovement saved = movements.save(m);
        audit(type == MovementType.PAID_OUT ? "PAID_OUT" : "PAID_IN", "SHIFT", s.getId(), s.getNumber(), s.getBranchId(),
                (type == MovementType.PAID_OUT ? "Cash paid out " : "Cash paid in ") + value + " on shift " + s.getNumber(),
                m.getReason(), null, Auditor.map("amount", value, "type", type.name()));
        return saved;
    }

    /** The cashier counts the drawer. Over or short by more than the tolerance needs a manager's review. */
    @Transactional
    public RegisterShift close(UUID shiftId, BigDecimal countedCash, String notes, Actor actor) {
        RegisterShift s = lockOpen(shiftId, actor);
        BigDecimal counted = countedCash.setScale(2, RoundingMode.HALF_UP);
        BigDecimal expected = totals(s).expected();
        BigDecimal variance = counted.subtract(expected);
        s.setStatus(ShiftStatus.CLOSED);
        s.setClosedBy(actor.id());
        s.setClosedByName(actor.name());
        s.setClosedAt(Instant.now());
        s.setCountedCash(counted);
        s.setExpectedCash(expected);
        s.setVariance(variance);
        s.setNotes(notes == null || notes.isBlank() ? null : notes.trim());
        s.setReviewRequired(variance.abs().compareTo(settings().getVarianceTolerance()) > 0);
        shifts.saveAndFlush(s);
        publish(EventTypes.REGISTER_SHIFT_CLOSED, s);
        audit("SHIFT_CLOSED", "SHIFT", s.getId(), s.getNumber(), s.getBranchId(),
                "Shift " + s.getNumber() + " closed" + (s.isReviewRequired() ? ", variance " + variance + " needs review"
                        : ", variance " + variance),
                s.getNotes(), null, Auditor.map("expected", expected, "counted", counted, "variance", variance,
                        "reviewRequired", s.isReviewRequired()));
        return s;
    }

    @Transactional
    public RegisterShift review(UUID shiftId, String note, Actor actor) {
        UUID branch = requireBranch(actor);
        RegisterShift s = shifts.lockById(shiftId).filter(x -> x.getBranchId().equals(branch))
                .orElseThrow(CashRegisterService::shiftNotFound);
        if (s.getStatus() != ShiftStatus.CLOSED || !s.isReviewRequired() || s.getReviewedAt() != null) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.review_not_needed");
        }
        s.setReviewedByName(actor.name());
        s.setReviewedAt(Instant.now());
        s.setReviewNote(note == null || note.isBlank() ? null : note.trim());
        audit("VARIANCE_REVIEWED", "SHIFT", s.getId(), s.getNumber(), s.getBranchId(),
                "Variance of shift " + s.getNumber() + " reviewed", s.getReviewNote(), null,
                Auditor.map("variance", s.getVariance()));
        return s;
    }

    // ------------------------------------------------------------------ helpers
    private RegisterShift lockOpen(UUID shiftId, Actor actor) {
        UUID branch = requireBranch(actor);
        RegisterShift s = shifts.lockById(shiftId).filter(x -> x.getBranchId().equals(branch))
                .orElseThrow(CashRegisterService::shiftNotFound);
        if (s.getStatus() != ShiftStatus.OPEN) {
            throw new BusinessException(HttpStatus.CONFLICT, "error.shift_not_open");
        }
        if (!s.getOpenedBy().equals(actor.id()) && !actor.manager()) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "error.shift_not_yours");
        }
        return s;
    }

    private BigDecimal sum(String sql, UUID shiftId) {
        BigDecimal v = jdbc.queryForObject(sql, BigDecimal.class, shiftId);
        return v == null ? BigDecimal.ZERO : v;
    }

    private static UUID requireBranch(Actor actor) {
        if (actor.branchId() == null) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "error.branch_required");
        }
        return actor.branchId();
    }

    private static BusinessException shiftNotFound() {
        return new BusinessException(HttpStatus.NOT_FOUND, "error.shift_not_found");
    }

    private void publish(String type, RegisterShift s) {
        outbox.publish(EventTopics.PAYMENT, s.getId().toString(), type,
                new RegisterShiftEvent(s.getId(), s.getNumber(), s.getRegisterId(), s.getRegisterName(), s.getBranchId(),
                        s.getOpenedByName(), s.getClosedByName(), s.getOpeningFloat(), s.getExpectedCash(),
                        s.getCountedCash(), s.getVariance(), s.isReviewRequired(), Instant.now()));
    }
}
