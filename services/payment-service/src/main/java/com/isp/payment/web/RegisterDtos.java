package com.isp.payment.web;

import com.isp.payment.domain.CashMovement;
import com.isp.payment.domain.MovementType;
import com.isp.payment.domain.Register;
import com.isp.payment.domain.RegisterSettings;
import com.isp.payment.domain.RegisterShift;
import com.isp.payment.domain.ShiftStatus;
import com.isp.payment.service.CashRegisterService.Totals;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class RegisterDtos {
    private RegisterDtos() { }

    public record RegisterDto(UUID id, UUID branchId, String name, boolean active) {
        public static RegisterDto from(Register r) {
            return new RegisterDto(r.getId(), r.getBranchId(), r.getName(), r.isActive());
        }
    }

    public record RegisterRequest(@NotBlank @Size(max = 60) String name, Boolean active) { }

    public record SettingsDto(boolean requireShiftForCash, BigDecimal varianceTolerance) {
        public static SettingsDto from(RegisterSettings s) {
            return new SettingsDto(s.isRequireShiftForCash(), s.getVarianceTolerance());
        }
    }

    public record SettingsRequest(boolean requireShiftForCash, @NotNull @DecimalMin("0.00") BigDecimal varianceTolerance) { }

    public record OpenShiftRequest(@NotNull UUID registerId, @NotNull @DecimalMin("0.00") BigDecimal openingFloat) { }

    public record MovementRequest(@NotNull MovementType type, @NotNull @DecimalMin("0.01") BigDecimal amount,
                                  @NotBlank @Size(max = 200) String reason) { }

    public record CloseRequest(@NotNull @DecimalMin("0.00") BigDecimal countedCash, @Size(max = 500) String notes) { }

    public record ReviewRequest(@Size(max = 300) String note) { }

    public record MovementDto(UUID id, MovementType type, BigDecimal amount, String reason, String createdByName,
                              Instant createdAt) {
        public static MovementDto from(CashMovement m) {
            return new MovementDto(m.getId(), m.getType(), m.getAmount(), m.getReason(), m.getCreatedByName(),
                    m.getCreatedAt());
        }
    }

    public record ShiftSummaryDto(UUID id, String number, UUID registerId, String registerName, UUID branchId,
                                  ShiftStatus status, String openedByName, Instant openedAt, Instant closedAt,
                                  BigDecimal countedCash, BigDecimal variance, boolean reviewRequired,
                                  boolean reviewed) {
        public static ShiftSummaryDto from(RegisterShift s) {
            return new ShiftSummaryDto(s.getId(), s.getNumber(), s.getRegisterId(), s.getRegisterName(),
                    s.getBranchId(), s.getStatus(), s.getOpenedByName(), s.getOpenedAt(), s.getClosedAt(),
                    s.getCountedCash(), s.getVariance(), s.isReviewRequired(), s.getReviewedAt() != null);
        }
    }

    /**
     * expectedCash and the variance are left out (null) while a shift is open and the viewer is not a manager:
     * the cashier counts the drawer without being told what it should hold.
     */
    public record ShiftDto(ShiftSummaryDto summary, BigDecimal openingFloat, BigDecimal cashSales,
                           BigDecimal cashRefunds, BigDecimal paidIn, BigDecimal paidOut, BigDecimal expectedCash,
                           String closedByName, String notes, String reviewedByName, Instant reviewedAt,
                           String reviewNote, List<MovementDto> movements) {
        public static ShiftDto from(RegisterShift s, Totals t, List<CashMovement> movements, boolean showExpected) {
            boolean show = showExpected || s.getStatus() == ShiftStatus.CLOSED;
            return new ShiftDto(ShiftSummaryDto.from(s), s.getOpeningFloat(), t.cashSales(), t.cashRefunds(),
                    t.paidIn(), t.paidOut(), show ? t.expected() : null, s.getClosedByName(), s.getNotes(),
                    s.getReviewedByName(), s.getReviewedAt(), s.getReviewNote(),
                    movements.stream().map(MovementDto::from).toList());
        }
    }
}
