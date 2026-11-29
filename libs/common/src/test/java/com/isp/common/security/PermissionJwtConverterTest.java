package com.isp.common.security;

import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PermissionJwtConverterTest {

    private final PermissionJwtConverter converter = new PermissionJwtConverter();

    private Jwt.Builder jwt() {
        return Jwt.withTokenValue("t").header("alg", "RS256").subject("user-1")
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60));
    }

    @Test
    void permissionsBecomeAuthoritiesAndRolesGetThePrefix() {
        var auth = converter.convert(jwt().claim("permissions", List.of("PRODUCT_VIEW", "SALE_CREATE"))
                .claim("roles", List.of("ADMIN")).build());
        assertThat(auth.getAuthorities()).extracting(GrantedAuthority::getAuthority)
                .containsExactlyInAnyOrder("PRODUCT_VIEW", "SALE_CREATE", "ROLE_ADMIN");
        assertThat(auth.getName()).isEqualTo("user-1");
    }

    @Test
    void aTokenWithoutClaimsHasNoAuthorities() {
        var auth = converter.convert(jwt().claim("x", "y").build());
        assertThat(auth.getAuthorities()).isEmpty();
    }
}
