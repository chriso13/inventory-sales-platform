package com.isp.credit.domain;

/** Only SUCCEEDED changes the balance. PENDING = check not cleared yet / card not confirmed yet. */
public enum PaymentStatus { PENDING, SUCCEEDED, FAILED }
