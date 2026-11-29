package com.isp.common.web;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.access.AccessDeniedException;

/** Told about every refused request (403). The audit library implements it; services need no code. */
@FunctionalInterface
public interface AccessDeniedListener {

    void onDenied(HttpServletRequest request, AccessDeniedException exception);
}
