package com.isp.common.web;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.access.AccessDeniedException;

import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

class GlobalExceptionHandlerTest {

    private GlobalExceptionHandler handler;
    private final MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/things");

    @BeforeEach
    void setUp() {
        ResourceBundleMessageSource source = new ResourceBundleMessageSource();
        source.setBasename("messages");
        source.setDefaultEncoding("UTF-8");
        source.setFallbackToSystemLocale(false);
        handler = new GlobalExceptionHandler(source);
        request.setRequestURI("/api/v1/things");
    }

    @AfterEach
    void reset() {
        LocaleContextHolder.resetLocaleContext();
    }

    @Test
    void businessExceptionKeepsItsStatusAndCode() {
        ResponseEntity<ApiError> r = handler.business(new BusinessException(HttpStatus.CONFLICT, "error.forbidden"), request);
        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(r.getBody()).isNotNull();
        assertThat(r.getBody().code()).isEqualTo("error.forbidden");
        assertThat(r.getBody().status()).isEqualTo(409);
        assertThat(r.getBody().path()).isEqualTo("/api/v1/things");
        assertThat(r.getBody().timestamp()).isNotNull();
    }

    @Test
    void accessDeniedIs403() {
        ResponseEntity<ApiError> r = handler.denied(new AccessDeniedException("x"), request);
        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(r.getBody().code()).isEqualTo("error.forbidden");
    }

    @Test
    void unexpectedErrorsAreHiddenBehindA500() {
        ResponseEntity<ApiError> r = handler.any(new IllegalStateException("secret internals"), request);
        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(r.getBody().message()).doesNotContain("secret internals");
    }

    @Test
    void theMessageFollowsTheRequestLanguage() {
        LocaleContextHolder.setLocale(Locale.ENGLISH);
        String en = handler.denied(new AccessDeniedException("x"), request).getBody().message();
        LocaleContextHolder.setLocale(Locale.FRENCH);
        String fr = handler.denied(new AccessDeniedException("x"), request).getBody().message();
        assertThat(en).isNotBlank();
        assertThat(fr).isNotBlank().isNotEqualTo(en);
    }
}
