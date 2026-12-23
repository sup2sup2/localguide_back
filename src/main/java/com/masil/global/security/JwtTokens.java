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
    /** 로그인 세션 번호(refresh_tokens.session_id) 클레임입니다. */
    public static final String SESSION_ID = "sid";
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

    /** 로그인 세션 번호가 없는 액세스 토큰입니다. 로그인 세션이 끝나도 채팅 연결을 끊을 수 없으므로 로그인에는 쓰지 않습니다. */
    public Jwt access(long userId, Instant now) {
        return access(userId, null, now);
    }

    /**
     * sessionId는 로그아웃할 때 그 로그인의 채팅 연결만 찾아 끊는 데 씁니다. 무작위 값이고 서명된 Refresh Token 없이는
     * 아무 권한이 없어, 토큰 주인에게 보여도 됩니다.
     */
    public Jwt access(long userId, String sessionId, Instant now) {
        return encode(userId, "access", sessionId, now, ACCESS_TTL);
    }

    public Jwt refresh(long userId, String sessionId, Instant now) {
        return encode(userId, "refresh", sessionId, now, REFRESH_TTL);
    }

    private Jwt encode(long userId, String use, String sessionId, Instant now, Duration ttl) {
        var claims = JwtClaimsSet.builder().issuer(ISSUER).subject(Long.toString(userId))
                .issuedAt(now).expiresAt(now.plus(ttl)).id(UUID.randomUUID().toString()).claim(TOKEN_USE, use);
        if (sessionId != null) {
            claims.claim(SESSION_ID, sessionId);
        }
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims.build()));
    }
}
