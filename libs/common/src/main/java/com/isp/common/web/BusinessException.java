package com.isp.common.web;

import org.springframework.http.HttpStatus;

/** Expected business failure. {@code code} is also the i18n message key (messages*.properties). */
public class BusinessException extends RuntimeException {
    private final HttpStatus status;
    private final String code;
    private final transient Object[] args;

    public BusinessException(HttpStatus status, String code, Object... args) {
        super(code);
        this.status = status;
        this.code = code;
        this.args = args;
    }

    public HttpStatus getStatus() { return status; }
    public String getCode() { return code; }
    public Object[] getArgs() { return args; }
}
