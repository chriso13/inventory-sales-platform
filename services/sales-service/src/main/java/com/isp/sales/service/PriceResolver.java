package com.isp.sales.service;

import com.isp.sales.domain.PriceTierInfo;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The one place that decides what a unit costs. Pure functions, no I/O.
 * Start from the base price (branch price when set, else the business-wide price). A wholesale customer gets the
 * wholesale price when it is lower. A quantity break applies to everyone once the quantity reaches it. The customer
 * always gets the lowest price that applies.
 */
public final class PriceResolver {
    private PriceResolver() { }

    /** Unit price at quantity 1. */
    public static BigDecimal basePrice(BigDecimal base, BigDecimal wholesale, boolean wholesaleCustomer) {
        if (wholesaleCustomer && wholesale != null && wholesale.compareTo(base) < 0) {
            return wholesale;
        }
        return base;
    }

    public static BigDecimal unitPrice(BigDecimal base, BigDecimal wholesale, boolean wholesaleCustomer,
                                       List<PriceTierInfo> tiers, int quantity) {
        BigDecimal best = basePrice(base, wholesale, wholesaleCustomer);
        for (PriceTierInfo t : tiers == null ? List.<PriceTierInfo>of() : tiers) {
            if (quantity >= t.getMinQuantity() && t.getUnitPrice().compareTo(best) < 0) {
                best = t.getUnitPrice();
            }
        }
        return best;
    }

    /** Tiers worth showing at the till: only those cheaper than the price at quantity 1, sorted by quantity. */
    public static List<PriceTierInfo> usefulTiers(BigDecimal base, BigDecimal wholesale, boolean wholesaleCustomer,
                                                  List<PriceTierInfo> tiers) {
        BigDecimal one = basePrice(base, wholesale, wholesaleCustomer);
        List<PriceTierInfo> out = new ArrayList<>();
        for (PriceTierInfo t : tiers == null ? List.<PriceTierInfo>of() : tiers) {
            if (t.getUnitPrice().compareTo(one) < 0) {
                out.add(t);
            }
        }
        out.sort(Comparator.comparingInt(PriceTierInfo::getMinQuantity));
        return out;
    }
}
