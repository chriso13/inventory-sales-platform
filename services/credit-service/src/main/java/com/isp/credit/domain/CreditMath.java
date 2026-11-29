package com.isp.credit.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The arithmetic of a credit account, with no framework code so it can be tested on its own.
 * Every amount has exactly two decimals. The rules (see docs): available = limit - outstanding, a purchase may
 * never exceed available, a repayment may never exceed what is owed, repayments clear the oldest purchase first.
 */
public final class CreditMath {
    private CreditMath() { }

    public static final BigDecimal ZERO = new BigDecimal("0.00");

    public static BigDecimal money(BigDecimal v) {
        return v.setScale(2, RoundingMode.HALF_UP);
    }

    public static BigDecimal available(BigDecimal creditLimit, BigDecimal outstanding) {
        return money(creditLimit.subtract(outstanding));
    }

    /** True when a purchase of {@code amount} fits in the remaining credit. */
    public static boolean canPurchase(BigDecimal creditLimit, BigDecimal outstanding, BigDecimal amount) {
        return amount.signum() > 0 && amount.compareTo(available(creditLimit, outstanding)) <= 0;
    }

    /** 0, 80 or 100: the highest threshold reached by the used part of the limit (used / limit). */
    public static int alertLevel(BigDecimal creditLimit, BigDecimal outstanding) {
        if (creditLimit.signum() <= 0) {
            return outstanding.signum() > 0 ? 100 : 0;
        }
        if (outstanding.compareTo(creditLimit) >= 0) {
            return 100;
        }
        // outstanding / limit >= 0.80  <=>  5 * outstanding >= 4 * limit
        if (outstanding.multiply(BigDecimal.valueOf(5)).compareTo(creditLimit.multiply(BigDecimal.valueOf(4))) >= 0) {
            return 80;
        }
        return 0;
    }

    /** Used part of the limit in percent, one decimal (for display). */
    public static BigDecimal utilizationPercent(BigDecimal creditLimit, BigDecimal outstanding) {
        if (creditLimit.signum() <= 0) {
            return outstanding.signum() > 0 ? new BigDecimal("100.0") : new BigDecimal("0.0");
        }
        return outstanding.multiply(BigDecimal.valueOf(100)).divide(creditLimit, 1, RoundingMode.HALF_UP);
    }

    // ---------------------------------------------------------------------------------- repayment allocation
    /** An unpaid purchase, already sorted oldest due date first by the caller. */
    public record Open(UUID purchaseId, BigDecimal remaining) { }

    public record Allocation(UUID purchaseId, BigDecimal amount, BigDecimal remainingAfter) { }

    /**
     * Spreads a repayment over the unpaid purchases, oldest first. The caller guarantees
     * {@code amount <= sum(remaining)}; anything that cannot be placed is reported as an error.
     */
    public static List<Allocation> allocate(List<Open> openOldestFirst, BigDecimal amount) {
        List<Allocation> result = new ArrayList<>();
        BigDecimal left = amount;
        for (Open o : openOldestFirst) {
            if (left.signum() == 0) {
                break;
            }
            BigDecimal part = left.min(o.remaining());
            if (part.signum() > 0) {
                result.add(new Allocation(o.purchaseId(), money(part), money(o.remaining().subtract(part))));
                left = left.subtract(part);
            }
        }
        if (left.signum() != 0) {
            throw new IllegalArgumentException("Repayment of " + amount + " is more than the " + (amount.subtract(left))
                    + " that is owed");
        }
        return result;
    }
}
