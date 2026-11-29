package com.isp.payment.web;

import com.isp.payment.domain.Payment;
import com.isp.payment.domain.PaymentMethod;
import com.isp.payment.domain.PaymentStatus;
import com.isp.payment.domain.Refund;
import com.isp.payment.service.PaymentService.AccountView;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class Dtos {
    private Dtos() { }

    /**
     * method: CASH | CHECK | CREDIT_CARD | DEBIT_CARD. For several payment methods on one sale ("split"),
     * create one payment per method, each with its own amount; their sum must equal the sale total.
     */
    public record CreatePaymentRequest(@NotNull UUID saleId,
                                       @NotNull PaymentMethod method,
                                       @NotNull @DecimalMin("0.01") @Digits(integer = 10, fraction = 2) BigDecimal amount,
                                       @DecimalMin("0.01") @Digits(integer = 10, fraction = 2) BigDecimal cashTendered,
                                       @Size(max = 40) String checkNumber,
                                       @Size(max = 100) String checkBank,
                                       @Size(max = 120) String checkPayer) { }

    public record BounceRequest(@NotBlank @Size(max = 300) String reason) { }

    public record RefundRequest(@NotNull @DecimalMin("0.01") @Digits(integer = 10, fraction = 2) BigDecimal amount,
                                @NotBlank @Size(max = 300) String reason) { }

    public record DevCardResultRequest(@NotBlank String outcome, String funding) { }

    public record PaymentDto(UUID id, UUID saleId, PaymentMethod method, PaymentStatus status, BigDecimal amount,
                             BigDecimal refundedAmount, BigDecimal cashTendered, BigDecimal cashChange,
                             String checkNumber, String checkBank, String checkPayer, String cardFunding,
                             String failureReason, String createdByName, Instant createdAt, Instant completedAt,
                             String clientSecret, String publishableKey) {
        public static PaymentDto from(Payment p) {
            return from(p, null, null);
        }

        /** clientSecret/publishableKey are returned only when a card payment is created (for Stripe.js). */
        public static PaymentDto from(Payment p, String clientSecret, String publishableKey) {
            return new PaymentDto(p.getId(), p.getSaleId(), p.getMethod(), p.getStatus(), p.getAmount(),
                    p.getRefundedAmount(), p.getCashTendered(), p.getCashChange(), p.getCheckNumber(),
                    p.getCheckBank(), p.getCheckPayer(), p.getCardFunding(), p.getFailureReason(),
                    p.getCreatedByName(), p.getCreatedAt(), p.getCompletedAt(), clientSecret, publishableKey);
        }
    }

    public record RefundDto(UUID id, UUID paymentId, UUID returnId, BigDecimal amount, String reason,
                            Instant createdAt) {
        public static RefundDto from(Refund r) {
            return new RefundDto(r.getId(), r.getPaymentId(), r.getReturnId(), r.getAmount(), r.getReason(),
                    r.getCreatedAt());
        }
    }

    public record AccountDto(UUID saleId, String saleNumber, BigDecimal total, BigDecimal received,
                             BigDecimal awaitingClearance, BigDecimal pendingCard, BigDecimal remaining,
                             String state, List<PaymentDto> payments, List<RefundDto> refunds) {
        public static AccountDto from(AccountView v) {
            return new AccountDto(v.account().getSaleId(), v.account().getSaleNumber(), v.account().getTotal(),
                    v.received(), v.awaitingClearance(), v.pending(), v.remaining(), v.account().getState(),
                    v.payments().stream().map(PaymentDto::from).toList(),
                    v.refunds().stream().map(RefundDto::from).toList());
        }
    }
}
