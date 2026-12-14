package com.masil.auth.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;

import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.masil.auth.dao.RefreshTokenDao;
import com.masil.auth.dto.Session;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.masil.global.security.JwtTokens;
import com.masil.user.dao.UserDao;

import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
public class AuthService {
    private final RefreshTokenDao refreshTokens;
    private final UserDao users;
    private final JwtTokens tokens;
    private final JwtDecoder refreshDecoder;

    public AuthService(RefreshTokenDao refreshTokens, UserDao users, JwtTokens tokens) {
        this.refreshTokens = refreshTokens;
        this.users = users;
        this.tokens = tokens;
        refreshDecoder = tokens.decoder("refresh");
    }

    @Transactional
    public String start(long userId) {
        lockUser(userId);
        refreshTokens.deleteExpired(userId);
        return issueRefresh(userId, UUID.randomUUID().toString(), Instant.now());
    }

    /** start와 같이 새 로그인 세션을 열고, refresh 응답과 같은 형태로 Access Token도 함께 돌려줍니다. */
    @Transactional
    public Session open(long userId) {
        lockUser(userId);
        refreshTokens.deleteExpired(userId);
        Instant now = Instant.now();
        String refresh = issueRefresh(userId, UUID.randomUUID().toString(), now);
        return new Session(Long.toString(userId), tokens.access(userId, now).getTokenValue(), refresh);
    }

    // The session revocation below must commit even though the request ends with 401.
    @Transactional(noRollbackFor = RefreshTokenReusedException.class)
    public Session rotate(String refreshToken) {
        Jwt jwt = decodeRefresh(refreshToken);
        long userId = Long.parseLong(jwt.getSubject());
        String sessionId = jwt.getClaimAsString("sid");
        lockUser(userId);
        int removed = refreshTokens.deleteActiveByHash(hash(refreshToken), userId);
        if (removed != 1) {
            // A validly signed token without a row was already rotated or logged out: revoke the whole session.
            refreshTokens.deleteBySession(userId, sessionId);
            log.warn("Refresh token reuse detected for user {}; session revoked", userId);
            throw new RefreshTokenReusedException();
        }
        Instant now = Instant.now();
        String rotated = issueRefresh(userId, sessionId, now);
        return new Session(Long.toString(userId), tokens.access(userId, now).getTokenValue(), rotated);
    }

    @Transactional
    public void logout(String refreshToken, String expectedUserId) {
        Jwt jwt;
        try {
            jwt = decodeRefresh(refreshToken);
        } catch (BusinessException ex) {
            // decodeRefresh only fails with INVALID_REFRESH_TOKEN; logging out without a valid token is a no-op.
            return;
        }
        if (expectedUserId != null && !expectedUserId.equals(jwt.getSubject())) {
            throw new BusinessException(ErrorCode.MEMBER_MISMATCH);
        }
        long userId = Long.parseLong(jwt.getSubject());
        if (users.findByIdForUpdate(userId).isPresent()) {
            refreshTokens.deleteBySession(userId, jwt.getClaimAsString("sid"));
        }
    }

    private void lockUser(long userId) {
        users.findByIdForUpdate(userId).orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
    }

    private Jwt decodeRefresh(String token) {
        if (token == null || token.isBlank()) {
            throw new BusinessException(ErrorCode.INVALID_REFRESH_TOKEN);
        }
        try {
            return refreshDecoder.decode(token);
        } catch (JwtException ex) {
            throw new BusinessException(ErrorCode.INVALID_REFRESH_TOKEN);
        }
    }

    private String issueRefresh(long userId, String sessionId, Instant now) {
        Jwt jwt = tokens.refresh(userId, sessionId, now);
        refreshTokens.insert(hash(jwt.getTokenValue()), sessionId, userId, Timestamp.from(jwt.getExpiresAt()));
        return jwt.getTokenValue();
    }

    private static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    static final class RefreshTokenReusedException extends BusinessException {
        RefreshTokenReusedException() {
            super(ErrorCode.REFRESH_TOKEN_REUSED);
        }
    }
}
