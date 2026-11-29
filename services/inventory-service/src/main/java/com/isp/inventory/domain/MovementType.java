package com.isp.inventory.domain;

public enum MovementType {
    STOCK_IN, STOCK_OUT, ADJUSTMENT, SALE, RETURN, TRANSFER_OUT, TRANSFER_IN,
    /** Cases of a wholesale product received / corrected (quantities are in cases). */
    CASE_STOCK_IN, CASE_ADJUSTMENT,
    /** Wholesale-to-retail conversion: cases leave (in cases) and single units arrive (in units). */
    CONVERSION_OUT, CONVERSION_IN,
    /** Cases sold / returned directly (quantities are in cases). */
    CASE_SALE, CASE_RETURN;

    /** True when the quantity of this movement is a number of cases, not single units. */
    public boolean isCase() {
        return this == CASE_STOCK_IN || this == CASE_ADJUSTMENT || this == CONVERSION_OUT || this == CASE_SALE
                || this == CASE_RETURN;
    }
}
