package com.isp.sales.service;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** All money arithmetic of a sale in one place (HALF_UP, 2 decimals, USD). */
public final class SaleCalculator {
    private SaleCalculator() { }

    public record Totals(BigDecimal subtotal, BigDecimal discount, BigDecimal tax, BigDecimal total) { }

    public static BigDecimal lineTotal(BigDecimal unitPrice, int quantity) {
        return unitPrice.multiply(BigDecimal.valueOf(quantity)).setScale(2, RoundingMode.HALF_UP);
    }

    /** tax = (subtotal - discount) x rate; total = subtotal - discount + tax. */
    public static Totals totals(BigDecimal subtotal, BigDecimal discount, BigDecimal taxRate) {
        BigDecimal d = discount == null ? BigDecimal.ZERO : discount.setScale(2, RoundingMode.HALF_UP);
        BigDecimal taxable = subtotal.subtract(d);
        BigDecimal tax = taxable.multiply(taxRate).setScale(2, RoundingMode.HALF_UP);
        return new Totals(subtotal, d, tax, taxable.add(tax));
    }

    /**
     * Refund for returned goods = their share of what the customer actually paid (discount and tax included):
     * gross x total / subtotal. Returning the last items refunds exactly what is left, so cents never get lost.
     */
    public static BigDecimal refundAmount(BigDecimal subtotal, BigDecimal total, BigDecimal grossReturned,
                                          BigDecimal alreadyRefunded, boolean everythingReturned) {
        BigDecimal left = total.subtract(alreadyRefunded);
        if (everythingReturned) {
            return left;
        }
        if (subtotal.signum() == 0) {
            return BigDecimal.ZERO.setScale(2);
        }
        BigDecimal share = grossReturned.multiply(total).divide(subtotal, 2, RoundingMode.HALF_UP);
        return share.min(left);
    }
}
