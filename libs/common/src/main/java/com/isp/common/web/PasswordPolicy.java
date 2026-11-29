package com.isp.common.web;

import org.springframework.http.HttpStatus;

import java.nio.charset.StandardCharsets;

/** Minimum password rules: 10+ characters, at least one letter and one digit, max 72 bytes (BCrypt limit). */
public final class PasswordPolicy {
    private PasswordPolicy() { }

    public static void validate(String password) {
        boolean ok = password != null
                && password.length() >= 10
                && password.getBytes(StandardCharsets.UTF_8).length <= 72
                && password.chars().anyMatch(Character::isLetter)
                && password.chars().anyMatch(Character::isDigit);
        if (!ok) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "error.password_policy");
        }
    }
}
