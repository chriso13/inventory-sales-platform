package com.isp.credit.domain;

/** ACTIVE can buy and repay; SUSPENDED can only repay; CLOSED is final (allowed only with nothing owed). */
public enum CreditStatus { ACTIVE, SUSPENDED, CLOSED }
