package com.isp.payment;

import com.isp.payment.domain.SaleAccount;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class SaleAccountTest {

    @Test
    void aNewAccountIsOpenAndNothingHasBeenNotified() {
        SaleAccount a = new SaleAccount(UUID.randomUUID(), "S-1", null, new BigDecimal("42.50"));
        assertThat(a.isOpen()).isTrue();
        assertThat(a.getState()).isEqualTo("OPEN");
        assertThat(a.getNotified()).isEqualTo("NONE");
        assertThat(a.getTotal()).isEqualByComparingTo("42.50");
        assertThat(a.getSaleNumber()).isEqualTo("S-1");
    }

    @Test
    void anAccountInAnotherStateIsNotOpen() {
        SaleAccount a = new SaleAccount(UUID.randomUUID(), "S-2", null, BigDecimal.TEN);
        a.setState("SETTLED");
        assertThat(a.isOpen()).isFalse();
    }
}
