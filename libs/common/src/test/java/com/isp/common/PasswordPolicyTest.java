package com.isp.common;

import com.isp.common.web.BusinessException;
import com.isp.common.web.PasswordPolicy;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PasswordPolicyTest {

    @Test
    void acceptsStrongPassword() {
        assertDoesNotThrow(() -> PasswordPolicy.validate("Correct-horse-42"));
    }

    @Test
    void rejectsTooShort() {
        assertThrows(BusinessException.class, () -> PasswordPolicy.validate("Ab1"));
    }

    @Test
    void rejectsMissingDigit() {
        assertThrows(BusinessException.class, () -> PasswordPolicy.validate("onlyletterspassword"));
    }

    @Test
    void rejectsMissingLetter() {
        assertThrows(BusinessException.class, () -> PasswordPolicy.validate("1234567890123"));
    }

    @Test
    void rejectsNull() {
        assertThrows(BusinessException.class, () -> PasswordPolicy.validate(null));
    }
}
