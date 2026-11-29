package com.isp.common.security;

/** Permission codes (module + action). Seeded by user-service migration V2; used in @PreAuthorize. */
public final class Permissions {
    private Permissions() { }

    public static final String PRODUCT_VIEW = "PRODUCT_VIEW";
    public static final String PRODUCT_CREATE = "PRODUCT_CREATE";
    public static final String PRODUCT_EDIT = "PRODUCT_EDIT";
    public static final String PRODUCT_DELETE = "PRODUCT_DELETE";
    public static final String PRODUCT_ASSIGN = "PRODUCT_ASSIGN";
    public static final String CATEGORY_MANAGE = "CATEGORY_MANAGE";
    public static final String INVENTORY_VIEW = "INVENTORY_VIEW";
    public static final String INVENTORY_ADJUST = "INVENTORY_ADJUST";
    /** Convert wholesale cases into retail units (internal inventory transfer, no sale or purchase). */
    public static final String INVENTORY_CONVERT = "INVENTORY_CONVERT";
    public static final String TRANSFER_REQUEST = "TRANSFER_REQUEST";
    public static final String TRANSFER_APPROVE = "TRANSFER_APPROVE";
    public static final String TRANSFER_RECEIVE = "TRANSFER_RECEIVE";
    public static final String PO_VIEW = "PO_VIEW";
    public static final String PO_CREATE = "PO_CREATE";
    public static final String PO_APPROVE = "PO_APPROVE";
    public static final String PO_APPROVE_HQ = "PO_APPROVE_HQ";
    public static final String PO_RECEIVE = "PO_RECEIVE";
    public static final String PO_POLICY = "PO_POLICY";
    public static final String AP_VIEW = "AP_VIEW";
    public static final String AP_CREATE = "AP_CREATE";
    public static final String AP_PAY = "AP_PAY";
    public static final String CUSTOMER_VIEW = "CUSTOMER_VIEW";
    public static final String CUSTOMER_MANAGE = "CUSTOMER_MANAGE";
    public static final String SALE_VIEW = "SALE_VIEW";
    public static final String SALE_CREATE = "SALE_CREATE";
    public static final String SALE_CANCEL = "SALE_CANCEL";
    public static final String PAYMENT_VIEW = "PAYMENT_VIEW";
    public static final String PAYMENT_PROCESS = "PAYMENT_PROCESS";
    public static final String REFUND_PROCESS = "REFUND_PROCESS";
    public static final String REPORT_VIEW = "REPORT_VIEW";
    public static final String REPORT_GENERATE = "REPORT_GENERATE";
    public static final String REPORT_DOWNLOAD = "REPORT_DOWNLOAD";
    public static final String REPORT_RECEIVE_EMAIL = "REPORT_RECEIVE_EMAIL";
    public static final String REPORT_MANAGE_RECIPIENTS = "REPORT_MANAGE_RECIPIENTS";
    public static final String USER_MANAGE = "USER_MANAGE";
    public static final String USER_TRANSFER = "USER_TRANSFER";
    /** Head office: works for the whole business, may choose any branch or All branches. */
    public static final String ALL_BRANCHES = "ALL_BRANCHES";
    public static final String ROLE_MANAGE = "ROLE_MANAGE";
    public static final String SETTINGS_MANAGE = "SETTINGS_MANAGE";
    /** Audit: general and inventory lines. The others widen what lines may be read or what may be done. */
    public static final String AUDIT_VIEW = "AUDIT_VIEW";
    public static final String AUDIT_VIEW_FINANCIAL = "AUDIT_VIEW_FINANCIAL";
    public static final String AUDIT_VIEW_SECURITY = "AUDIT_VIEW_SECURITY";
    public static final String AUDIT_DASHBOARD = "AUDIT_DASHBOARD";
    public static final String AUDIT_VERIFY = "AUDIT_VERIFY";
    public static final String AUDIT_EXPORT = "AUDIT_EXPORT";
    public static final String AUDIT_REPORT_MANAGE = "AUDIT_REPORT_MANAGE";
    public static final String AUDIT_ALERT_MANAGE = "AUDIT_ALERT_MANAGE";
    public static final String AUDIT_SETTINGS = "AUDIT_SETTINGS";
    public static final String NOTIFICATION_MANAGE = "NOTIFICATION_MANAGE";
    public static final String CREDIT_VIEW = "CREDIT_VIEW";
    public static final String CREDIT_MANAGE = "CREDIT_MANAGE";
    public static final String CREDIT_PURCHASE = "CREDIT_PURCHASE";
    public static final String CREDIT_PAYMENT = "CREDIT_PAYMENT";
    public static final String CREDIT_WRITEOFF = "CREDIT_WRITEOFF";
    public static final String REGISTER_OPERATE = "REGISTER_OPERATE";
    public static final String REGISTER_VIEW = "REGISTER_VIEW";
    public static final String REGISTER_MANAGE = "REGISTER_MANAGE";
}
