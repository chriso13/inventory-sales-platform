package com.isp.customer;

import com.isp.customer.domain.Customer;
import com.isp.customer.domain.CustomerType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class CustomerTest {

    @Test
    void displayNameUsesCompanyForBusinesses() {
        Customer c = new Customer();
        c.setType(CustomerType.BUSINESS);
        c.setCompanyName("Acme Corp");
        c.setFirstName("Jane");
        c.setLastName("Doe");
        assertThat(c.displayName()).isEqualTo("Acme Corp");
    }

    @Test
    void displayNameUsesFullNameForIndividuals() {
        Customer c = new Customer();
        c.setFirstName("Jane");
        c.setLastName("Doe");
        assertThat(c.displayName()).isEqualTo("Jane Doe");
    }

    @Test
    void purchasesAccumulateStatistics() {
        Customer c = new Customer();
        Instant first = Instant.parse("2026-01-01T10:00:00Z");
        Instant later = Instant.parse("2026-02-01T10:00:00Z");
        c.recordPurchase(new BigDecimal("10.50"), later);
        c.recordPurchase(new BigDecimal("4.50"), first);
        assertThat(c.getOrderCount()).isEqualTo(2);
        assertThat(c.getTotalSpent()).isEqualByComparingTo("15.00");
        assertThat(c.getLastPurchaseAt()).isEqualTo(later);   // an older sale never moves it back
    }
}
