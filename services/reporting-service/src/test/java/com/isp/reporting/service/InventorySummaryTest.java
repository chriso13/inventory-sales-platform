package com.isp.reporting.service;

import com.isp.reporting.service.InventoryClient.StockRow;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class InventorySummaryTest {

    private static StockRow row(String sku, int onHand, int min, String value) {
        return new StockRow(sku, sku, onHand, 0, min, BigDecimal.ONE, new BigDecimal(value));
    }

    @Test
    void summarizesValueOutOfStockAndLowStock() {
        var s = InventoryClient.summarize(List.of(row("A", 10, 5, "100.00"), row("B", 3, 5, "30.00"),
                row("C", 0, 5, "0.00"), row("D", 2, 0, "20.00")));
        assertThat(s.products()).isEqualTo(4);
        assertThat(s.units()).isEqualTo(15);
        assertThat(s.value()).isEqualByComparingTo("150.00");
        assertThat(s.outOfStock()).isEqualTo(1);
        assertThat(s.lowStock()).extracting("sku").containsExactly("B");   // C is out, D has no minimum
    }
}
