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
import com.masil.member.dao.MemberDao;

import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
public class AuthService {
    private final RefreshTokenDao refreshTokens;
    private final MemberDao members;
    private final JwtTokens tokens;
    private final JwtDecoder refreshDecoder;

    public AuthService(RefreshTokenDao refreshTokens, MemberDao members, JwtTokens tokens) {
        this.refreshTokens = refreshTokens;
        this.members = members;
        this.tokens = tokens;
        refreshDecoder = tokens.decoder("refresh");
    }

    @Transactional
    public String start(long memberId) {
        lockMember(memberId);
        refreshTokens.deleteExpired(memberId);
        return issueRefresh(memberId, UUID.randomUUID().toString(), Instant.now());
    }

    // The session revocation below must commit even though the request ends with 401.
    @Transactional(noRollbackFor = RefreshTokenReusedException.class)
    public Session rotate(String refreshToken) {
        Jwt jwt = decodeRefresh(refreshToken);
        long memberId = Long.parseLong(jwt.getSubject());
        String sessionId = jwt.getClaimAsString("sid");
        lockMember(memberId);
        int removed = refreshTokens.deleteActiveByHash(hash(refreshToken), memberId);
        if (removed != 1) {
            // A validly signed token without a row was already rotated or logged out: revoke the whole session.
            refreshTokens.deleteBySession(memberId, sessionId);
            log.warn("Refresh token reuse detected for member {}; session revoked", memberId);
            throw new RefreshTokenReusedException();
        }
        Instant now = Instant.now();
        String rotated = issueRefresh(memberId, sessionId, now);
        return new Session(Long.toString(memberId), tokens.access(memberId, now).getTokenValue(), rotated);
    }

    @Transactional
    public void logout(String refreshToken, String expectedMemberId) {
        Jwt jwt;
        try {
            jwt = decodeRefresh(refreshToken);
        } catch (BusinessException ex) {
            // decodeRefresh only fails with INVALID_REFRESH_TOKEN; logging out without a valid token is a no-op.
            return;
        }
        if (expectedMemberId != null && !expectedMemberId.equals(jwt.getSubject())) {
            throw new BusinessException(ErrorCode.MEMBER_MISMATCH);
        }
        long memberId = Long.parseLong(jwt.getSubject());
        if (members.lock(memberId).isPresent()) {
            refreshTokens.deleteBySession(memberId, jwt.getClaimAsString("sid"));
        }
    }

    private void lockMember(long memberId) {
        members.lock(memberId).orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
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

    private String issueRefresh(long memberId, String sessionId, Instant now) {
        Jwt jwt = tokens.refresh(memberId, sessionId, now);
        refreshTokens.insert(hash(jwt.getTokenValue()), sessionId, memberId, Timestamp.from(jwt.getExpiresAt()));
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
