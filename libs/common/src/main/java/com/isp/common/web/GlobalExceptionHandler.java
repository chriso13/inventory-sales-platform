package com.isp.common.web;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.Instant;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;

/** Translates exceptions into localized {@link ApiError} responses (English default, French on Accept-Language: fr). */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);
    private final MessageSource messages;

    private List<AccessDeniedListener> deniedListeners = List.of();

    public GlobalExceptionHandler(MessageSource messages) {
        this.messages = messages;
    }

    /** Optional: present when the audit library is on the classpath. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setDeniedListeners(List<AccessDeniedListener> listeners) {
        this.deniedListeners = listeners == null ? List.of() : listeners;
    }

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ApiError> business(BusinessException ex, HttpServletRequest req) {
        return build(ex.getStatus(), ex.getCode(), ex.getArgs(), req, null);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> validation(MethodArgumentNotValidException ex, HttpServletRequest req) {
        Map<String, String> details = new LinkedHashMap<>();
        ex.getBindingResult().getFieldErrors()
                .forEach(f -> details.putIfAbsent(f.getField(), f.getDefaultMessage()));
        return build(HttpStatus.BAD_REQUEST, "error.validation", null, req, details);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiError> unreadable(HttpMessageNotReadableException ex, HttpServletRequest req) {
        return build(HttpStatus.BAD_REQUEST, "error.malformed_request", null, req, null);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiError> denied(AccessDeniedException ex, HttpServletRequest req) {
        for (AccessDeniedListener l : deniedListeners) {
            try {
                l.onDenied(req, ex);
            } catch (RuntimeException e) {
                log.warn("Access-denied listener failed: {}", e.toString());   // never turn a 403 into a 500
            }
        }
        return build(HttpStatus.FORBIDDEN, "error.forbidden", null, req, null);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> any(Exception ex, HttpServletRequest req) {
        if (ex instanceof ErrorResponse er) {           // standard Spring MVC errors (404, 405, 415 ...)
            HttpStatus status = HttpStatus.valueOf(er.getStatusCode().value());
            return build(status, "error.http." + status.value(), null, req, null);
        }
        log.error("Unhandled exception on {}", req.getRequestURI(), ex);
        return build(HttpStatus.INTERNAL_SERVER_ERROR, "error.internal", null, req, null);
    }

    private ResponseEntity<ApiError> build(HttpStatus status, String code, Object[] args,
                                           HttpServletRequest req, Map<String, String> details) {
        String msg = messages.getMessage(code, args, status.getReasonPhrase(), LocaleContextHolder.getLocale());
        return ResponseEntity.status(status)
                .body(new ApiError(Instant.now(), status.value(), code, msg, req.getRequestURI(), details));
    }
}
