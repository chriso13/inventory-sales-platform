package com.isp.sales.service;

import com.isp.sales.domain.PriceTierInfo;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PriceResolverTest {
    private static BigDecimal d(String v) { return new BigDecimal(v); }

    private final List<PriceTierInfo> tiers = List.of(new PriceTierInfo(10, d("8.50")), new PriceTierInfo(50, d("7.00")));

    @Test
    void retailCustomerPaysTheBasePriceBelowTheFirstBreak() {
        assertThat(PriceResolver.unitPrice(d("10.00"), d("9.00"), false, tiers, 3)).isEqualByComparingTo("10.00");
    }

    @Test
    void wholesaleCustomerGetsTheWholesalePrice() {
        assertThat(PriceResolver.unitPrice(d("10.00"), d("9.00"), true, tiers, 3)).isEqualByComparingTo("9.00");
    }

    @Test
    void wholesalePriceHigherThanBaseIsIgnored() {
        assertThat(PriceResolver.unitPrice(d("10.00"), d("12.00"), true, List.of(), 1)).isEqualByComparingTo("10.00");
    }

    @Test
    void quantityBreakAppliesToEveryoneAndTheLowestWins() {
        assertThat(PriceResolver.unitPrice(d("10.00"), null, false, tiers, 10)).isEqualByComparingTo("8.50");
        assertThat(PriceResolver.unitPrice(d("10.00"), d("9.00"), true, tiers, 60)).isEqualByComparingTo("7.00");
    }

    @Test
    void wholesalePriceBeatsAShallowBreak() {
        assertThat(PriceResolver.unitPrice(d("10.00"), d("8.00"), true, tiers, 10)).isEqualByComparingTo("8.00");
    }

    @Test
    void usefulTiersDropBreaksThatAreNotCheaperThanTheStartingPrice() {
        assertThat(PriceResolver.usefulTiers(d("10.00"), d("7.50"), true, tiers)).hasSize(1);
    }
}
