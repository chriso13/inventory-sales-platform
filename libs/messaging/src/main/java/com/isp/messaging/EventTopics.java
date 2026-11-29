package com.isp.messaging;

/** One topic per domain (created in docker-compose; each has a ".DLT" dead-letter topic). */
public final class EventTopics {
    private EventTopics() { }
    public static final String PRODUCT = "product.events";
    public static final String INVENTORY = "inventory.events";
    public static final String SALES = "sales.events";
    public static final String PAYMENT = "payment.events";
    public static final String CUSTOMER = "customer.events";
    public static final String REPORT = "report.events";
    public static final String NOTIFICATION = "notification.events";
    public static final String USER = "user.events";
    public static final String AUDIT = "audit.events";
    public static final String CREDIT = "credit.events";
    public static final String BRANCH = "branch.events";
    public static final String PURCHASING = "purchasing.events";
}
