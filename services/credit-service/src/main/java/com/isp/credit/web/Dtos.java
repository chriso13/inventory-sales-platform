package com.isp.credit.web;

import com.isp.credit.domain.CreditAccount;
import com.isp.credit.domain.CreditMath;
import com.isp.credit.domain.CreditPayment;
import com.isp.credit.domain.CreditPurchase;
import com.isp.credit.domain.CreditSettings;
import com.isp.credit.domain.CreditStatus;
import com.isp.credit.domain.CreditTransaction;
import com.isp.credit.domain.PaymentMethod;
import com.isp.credit.domain.PaymentStatus;
import com.isp.credit.domain.PurchaseStatus;
import com.isp.credit.domain.TransactionType;
import com.isp.credit.service.CreditPurchaseService.StoredLine;
import com.isp.messaging.Events;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class Dtos {
    private Dtos() { }

    // ------------------------------------------------------------------ requests
    public record CreateAccountRequest(@NotNull UUID customerId,
                                       @NotNull @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal creditLimit,
                                       LocalDate expiresOn,
                                       @Size(max = 500) String notes) { }

    /** expiresOn replaces the current expiry date (null = no expiry). */
    public record UpdateLimitRequest(@NotNull @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal creditLimit,
                                     LocalDate expiresOn,
                                     @NotBlank @Size(max = 300) String reason) { }

    public record UpdateStatusRequest(@NotNull CreditStatus status, @Size(max = 300) String reason) { }

    public record PurchaseRequest(@NotNull UUID saleId) { }

    /** full = pay everything that is owed (amount ignored); otherwise pay {@code amount} (an installment). */
    public record PaymentRequest(@NotNull UUID accountId,
                                 @DecimalMin("0.01") @Digits(integer = 10, fraction = 2) BigDecimal amount,
                                 boolean full,
                                 @NotNull PaymentMethod method,
                                 @Size(max = 40) String checkNumber,
                                 @Size(max = 100) String checkBank) { }

    public record BounceRequest(@NotBlank @Size(max = 300) String reason) { }

    /** outcome: SUCCEEDED or FAILED (development card gateway only). */
    public record CardResultRequest(@NotBlank String outcome, @Size(max = 300) String reason) { }

    public record SettingsRequest(@Min(1) @Max(365) int paymentTermDays,
                                  @Min(0) @Max(60) int reminderDaysBefore,
                                  boolean remindersEnabled) { }

    // ------------------------------------------------------------------ responses
    public record AccountDto(UUID id, String accountNumber, UUID customerId, String customerName,
                             BigDecimal creditLimit, BigDecimal outstanding, BigDecimal available,
                             BigDecimal totalCreditUsed, BigDecimal totalRepaid, BigDecimal utilizationPercent,
                             CreditStatus status, Instant approvedAt, LocalDate expiresOn, boolean expired,
                             String approvedBy, String notes, Instant createdAt) {
        public static AccountDto from(CreditAccount a, String customerName, LocalDate today) {
            return new AccountDto(a.getId(), a.getAccountNumber(), a.getCustomerId(), customerName,
                    a.getCreditLimit(), a.getOutstanding(), a.available(), a.getTotalCreditUsed(), a.getTotalRepaid(),
                    CreditMath.utilizationPercent(a.getCreditLimit(), a.getOutstanding()), a.getStatus(),
                    a.getApprovedAt(), a.getExpiresOn(), a.expired(today), a.getApprovedBy(), a.getNotes(),
                    a.getCreatedAt());
        }
    }

    /** What the POS needs: can this customer buy on credit, and up to how much. */
    public record BalanceDto(UUID accountId, UUID customerId, String customerName, CreditStatus status,
                             BigDecimal creditLimit, BigDecimal outstanding, BigDecimal available,
                             BigDecimal utilizationPercent, boolean canPurchase) {
        public static BalanceDto from(AccountDto a) {
            return new BalanceDto(a.id(), a.customerId(), a.customerName(), a.status(), a.creditLimit(),
                    a.outstanding(), a.available(), a.utilizationPercent(),
                    a.status() == CreditStatus.ACTIVE && !a.expired());
        }
    }

    public record LineDto(String sku, String name, int quantity, BigDecimal unitPrice) { }

    public record PurchaseDto(UUID id, UUID saleId, String saleNumber, BigDecimal amount, BigDecimal remaining,
                              PurchaseStatus status, Instant purchasedAt, LocalDate dueDate, boolean overdue,
                              List<LineDto> lines, BigDecimal writtenOff, String writeOffReason) {
        public static PurchaseDto from(CreditPurchase p, LocalDate today) {
            List<LineDto> lines = List.of();
            if (p.getLinesJson() != null) {
                try {
                    List<StoredLine> stored = Events.MAPPER.readValue(p.getLinesJson(),
                            com.isp.credit.service.CreditPurchaseService.LINES);
                    lines = stored.stream().map(l -> new LineDto(l.sku(), l.name(), l.quantity(), l.unitPrice())).toList();
                } catch (Exception ignored) {
                    // a line list that cannot be read is simply not shown
                }
            }
            boolean overdue = p.getStatus() == PurchaseStatus.OPEN && p.getRemaining().signum() > 0
                    && p.getDueDate().isBefore(today);
            return new PurchaseDto(p.getId(), p.getSaleId(), p.getSaleNumber(), p.getAmount(), p.getRemaining(),
                    p.getStatus(), p.getPurchasedAt(), p.getDueDate(), overdue, lines, p.getWrittenOff(),
                    p.getWriteOffReason());
        }
    }

    public record PaymentDto(UUID id, String reference, UUID accountId, UUID customerId, BigDecimal amount,
                             PaymentMethod method, PaymentStatus status, boolean fullPayment, String checkNumber,
                             String checkBank, String failureReason, BigDecimal remainingAfter,
                             String createdByName, Instant createdAt, Instant completedAt) {
        public static PaymentDto from(CreditPayment p) {
            return new PaymentDto(p.getId(), p.getReference(), p.getAccountId(), p.getCustomerId(), p.getAmount(),
                    p.getMethod(), p.getStatus(), p.isFullPayment(), p.getCheckNumber(), p.getCheckBank(),
                    p.getFailureReason(), p.getRemainingAfter(), p.getCreatedByName(), p.getCreatedAt(),
                    p.getCompletedAt());
        }
    }

    public record TransactionDto(UUID id, TransactionType type, BigDecimal amount, BigDecimal outstandingAfter,
                                 BigDecimal availableAfter, BigDecimal limitAfter, CreditStatus statusAfter,
                                 String referenceNumber, String description, String createdByName, Instant createdAt) {
        public static TransactionDto from(CreditTransaction t) {
            return new TransactionDto(t.getId(), t.getType(), t.getAmount(), t.getOutstandingAfter(),
                    t.getAvailableAfter(), t.getLimitAfter(), t.getStatusAfter(), t.getReferenceNumber(),
                    t.getDescription(), t.getCreatedByName(), t.getCreatedAt());
        }
    }

    /** Everything about an account for a period: what the customer sees on a statement. */
    public record StatementDto(AccountDto account, LocalDate from, LocalDate to, BigDecimal openingBalance,
                               BigDecimal totalPurchases, BigDecimal totalRepayments, BigDecimal closingBalance,
                               List<TransactionDto> entries, List<PurchaseDto> purchases, List<PaymentDto> payments,
                               Instant generatedAt, BigDecimal totalWrittenOff) { }

    public record SettingsDto(int paymentTermDays, int reminderDaysBefore, boolean remindersEnabled,
                              Instant updatedAt, String updatedBy) {
        public static SettingsDto from(CreditSettings s) {
            return new SettingsDto(s.getPaymentTermDays(), s.getReminderDaysBefore(), s.isRemindersEnabled(),
                    s.getUpdatedAt(), s.getUpdatedBy());
        }
    }

    public record CustomerOptionDto(UUID customerId, String customerNumber, String displayName) { }

    public record DashRow(UUID accountId, UUID customerId, String customerName, BigDecimal creditLimit,
                          BigDecimal outstanding, BigDecimal available, BigDecimal utilizationPercent,
                          CreditStatus status) { }

    public record DashboardDto(BigDecimal totalApprovedCredit, BigDecimal totalCreditUsed,
                               BigDecimal totalOutstanding, BigDecimal totalAvailable, BigDecimal totalPaymentsReceived,
                               long activeAccounts, long suspendedAccounts, long customersWithBalance,
                               long customersFullyRepaid, long customersNearLimit, long overdueAccounts,
                               BigDecimal overdueAmount, List<DashRow> withBalance, List<DashRow> fullyRepaid,
                               List<DashRow> suspended, List<DashRow> nearLimit) { }

    public record WriteOffRequest(@jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max = 300)
                                  String reason) { }

    /** What customers owe, by how late it is. Amounts are in the business currency. */
    public record ReceivableAgingRow(UUID accountId, UUID customerId, String customerName, BigDecimal notDue,
                                     BigDecimal days1to30, BigDecimal days31to60, BigDecimal days61to90,
                                     BigDecimal over90, BigDecimal total, int purchases) { }

    public record ReceivableAgingDto(LocalDate asOf, boolean allBranches, List<ReceivableAgingRow> customers,
                                     ReceivableAgingRow totals) { }
}
