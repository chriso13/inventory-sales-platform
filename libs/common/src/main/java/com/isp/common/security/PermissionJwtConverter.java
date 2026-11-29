package com.isp.common.security;

import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Maps JWT claims to Spring authorities: each entry of "permissions" becomes an authority
 * (use hasAuthority('USER_MANAGE')) and each "roles" entry becomes ROLE_xxx. Principal name = user id (sub).
 */
@Component
public class PermissionJwtConverter implements Converter<Jwt, AbstractAuthenticationToken> {

    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {
        Set<GrantedAuthority> authorities = new HashSet<>();
        claim(jwt, "permissions").forEach(p -> authorities.add(new SimpleGrantedAuthority(p)));
        claim(jwt, "roles").forEach(r -> authorities.add(new SimpleGrantedAuthority("ROLE_" + r)));
        return new JwtAuthenticationToken(jwt, authorities, jwt.getSubject());
    }

    private static List<String> claim(Jwt jwt, String name) {
        List<String> values = jwt.getClaimAsStringList(name);
        return values == null ? List.of() : values;
    }
}
