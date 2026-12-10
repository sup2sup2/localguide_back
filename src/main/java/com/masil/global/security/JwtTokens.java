package com.masil.global.security;

import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

public final class JwtTokens {
    public static final Duration ACCESS_TTL = Duration.ofHours(1);
    public static final Duration REFRESH_TTL = Duration.ofDays(14);
    private static final String ISSUER = "masil";
    private static final String TOKEN_USE = "token_use";
    private final JwtEncoder encoder;
    private final SecretKey key;

    public JwtTokens(String base64Secret) {
        byte[] bytes = Base64.getDecoder().decode(base64Secret);
        if (bytes.length < 32) {
            throw new IllegalArgumentException("MASIL_JWT_SECRET must contain at least 32 Base64-encoded bytes.");
        }
        key = new SecretKeySpec(bytes, "HmacSHA256");
        encoder = NimbusJwtEncoder.withSecretKey(key).algorithm(MacAlgorithm.HS256).build();
    }

    public NimbusJwtDecoder decoder(String tokenUse) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(ISSUER),
                new JwtClaimValidator<String>(TOKEN_USE, tokenUse::equals)));
        return decoder;
    }

    public Jwt access(long memberId, Instant now) {
        return encode(memberId, "access", null, now, ACCESS_TTL);
    }

    public Jwt refresh(long memberId, String sessionId, Instant now) {
        return encode(memberId, "refresh", sessionId, now, REFRESH_TTL);
    }

    private Jwt encode(long memberId, String use, String sessionId, Instant now, Duration ttl) {
        var claims = JwtClaimsSet.builder().issuer(ISSUER).subject(Long.toString(memberId))
                .issuedAt(now).expiresAt(now.plus(ttl)).id(UUID.randomUUID().toString()).claim(TOKEN_USE, use);
        if (sessionId != null) {
            claims.claim("sid", sessionId);
        }
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims.build()));
    }
}
