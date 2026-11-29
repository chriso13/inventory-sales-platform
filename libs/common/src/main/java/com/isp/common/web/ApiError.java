package com.isp.common.web;

import java.time.Instant;
import java.util.Map;

/** Uniform error body returned by every service. {@code message} is localized (en/fr). */
public record ApiError(Instant timestamp, int status, String code, String message, String path,
                       Map<String, String> details) {
}
