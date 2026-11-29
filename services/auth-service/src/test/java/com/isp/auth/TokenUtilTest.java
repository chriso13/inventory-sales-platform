package com.isp.auth.service;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class TokenUtilTest {

    @Test
    void opaqueTokensAreLongUrlSafeAndUnique() {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 200; i++) {
            String t = TokenUtil.newOpaqueToken();
            assertThat(t).hasSize(43).matches("[A-Za-z0-9_-]+");
            assertThat(seen.add(t)).isTrue();
        }
    }

    @Test
    void sha256MatchesTheKnownVector() {
        assertThat(TokenUtil.sha256("abc"))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }

    @Test
    void sha256IsDeterministicAndSensitive() {
        assertThat(TokenUtil.sha256("token")).isEqualTo(TokenUtil.sha256("token")).isNotEqualTo(TokenUtil.sha256("Token"));
    }
}
