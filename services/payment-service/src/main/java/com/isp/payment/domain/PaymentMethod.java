package com.isp.payment.domain;

public enum PaymentMethod {
    CASH, CHECK, CREDIT_CARD, DEBIT_CARD;

    public boolean isCard() {
        return this == CREDIT_CARD || this == DEBIT_CARD;
    }
}
