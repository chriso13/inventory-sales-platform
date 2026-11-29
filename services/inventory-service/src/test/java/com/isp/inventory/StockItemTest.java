package com.isp.inventory;

import com.isp.inventory.domain.StockItem;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class StockItemTest {

    private StockItem item() {
        return new StockItem(UUID.randomUUID(), UUID.randomUUID(), "SKU-1", "Widget", true);
    }

    @Test
    void firstReceiptSetsAverageCost() {
        StockItem s = item();
        s.receive(10, new BigDecimal("2.00"));
        assertThat(s.getQuantityOnHand()).isEqualTo(10);
        assertThat(s.getAverageCost()).isEqualByComparingTo("2.0000");
    }

    @Test
    void secondReceiptUsesWeightedAverage() {
        StockItem s = item();
        s.receive(10, new BigDecimal("2.00"));   // 20.00
        s.receive(30, new BigDecimal("4.00"));   // +120.00 => 140 / 40 = 3.50
        assertThat(s.getAverageCost()).isEqualByComparingTo("3.5000");
        assertThat(s.stockValue()).isEqualByComparingTo("140.00");
    }

    @Test
    void removalKeepsAverageCost() {
        StockItem s = item();
        s.receive(10, new BigDecimal("2.50"));
        s.remove(4);
        assertThat(s.getQuantityOnHand()).isEqualTo(6);
        assertThat(s.getAverageCost()).isEqualByComparingTo("2.5000");
    }

    @Test
    void availableExcludesReserved() {
        StockItem s = item();
        s.receive(10, BigDecimal.ONE);
        s.setReservedQuantity(3);
        assertThat(s.available()).isEqualTo(7);
    }
}
