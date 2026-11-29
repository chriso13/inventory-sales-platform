package com.isp.auth.service;

import com.isp.auth.config.AuthProperties;
import com.isp.auth.config.JwtConfig;
import com.isp.common.contract.UserAuthorities;
import com.isp.common.security.Permissions;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.UUID;

/** Builds short-lived RS256 access tokens carrying roles and permissions. */
@Service
public class JwtService {

    private final JwtEncoder encoder;
    private final AuthProperties props;

    public JwtService(JwtEncoder encoder, AuthProperties props) {
        this.encoder = encoder;
        this.props = props;
    }

    /**
     * workingBranchId is the branch the session works in (null = All branches, head office only).
     * Services read it with BranchScope; it is never taken from a request.
     */
    public String createAccessToken(UserAuthorities user, UUID workingBranchId) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(props.issuer())
                .subject(user.userId().toString())
                .issuedAt(now)
                .expiresAt(now.plus(props.accessTokenTtl()))
                .id(UUID.randomUUID().toString())
                .claim("username", user.username())
                .claim("name", user.fullName())
                .claim("lang", user.language())
                .claim("roles", user.roles())
                .claim("permissions", user.permissions())
                .claim("headOffice", user.permissions().contains(Permissions.ALL_BRANCHES))
                .claim("branchId", workingBranchId == null ? "" : workingBranchId.toString())
                .build();
        JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256).keyId(JwtConfig.KEY_ID).build();
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }
}
