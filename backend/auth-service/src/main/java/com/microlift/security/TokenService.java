package com.microlift.security;

import com.microlift.common.security.JwtClaims;
import com.microlift.entity.User;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

/**
 * Issues access tokens: RS256-signed JWTs that state who the user is and what they may do.
 * The subject is the user ID, never the email, so tokens carry no personal data.
 */
@Service
public class TokenService {

    private static final String NO_KYC = "NONE";

    private final JwtEncoder encoder;
    private final String issuer;
    private final Duration accessTokenLifetime;

    public TokenService(JwtEncoder encoder,
            @Value("${microlift.security.jwt.issuer:" + JwtClaims.DEFAULT_ISSUER + "}") String issuer,
            @Value("${microlift.security.jwt.access-ttl:15m}") Duration accessTokenLifetime) {
        this.encoder = encoder;
        this.issuer = issuer;
        this.accessTokenLifetime = accessTokenLifetime;
    }

    public IssuedToken issue(User user) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(issuer)
                .subject(String.valueOf(user.getId()))
                .id(UUID.randomUUID().toString())
                .issuedAt(now)
                .expiresAt(now.plus(accessTokenLifetime))
                .claim(JwtClaims.ROLES, List.of(user.getRole().name()))
                .claim(JwtClaims.KYC, user.getKycStatus() == null ? NO_KYC : user.getKycStatus())
                .claim(JwtClaims.ISSUED_AT_MILLIS, now.toEpochMilli())
                .build();
        JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256).build();
        String value = encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        return new IssuedToken(value, accessTokenLifetime.toSeconds());
    }

    /** A signed token and how many seconds it stays valid. */
    public record IssuedToken(String value, long expiresInSeconds) {
    }
}
