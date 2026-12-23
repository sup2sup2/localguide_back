package com.masil.auth.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.masil.auth.dao.RefreshTokenDao;
import com.masil.auth.dto.LogoutEvent;
import com.masil.auth.dto.RefreshTokenRow;
import com.masil.auth.dto.Session;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.masil.global.security.JwtTokens;
import com.masil.user.dao.UserDao;

import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
public class AuthService {
    /** 바꾼 Refresh Token을 더 받아 주는 시간입니다(docs/features/auth.md 정책 8번). */
    static final Duration ROTATION_GRACE = Duration.ofSeconds(10);

    private final RefreshTokenDao refreshTokens;
    private final UserDao users;
    private final JwtTokens tokens;
    private final JwtDecoder refreshDecoder;
    private final ApplicationEventPublisher events;

    public AuthService(RefreshTokenDao refreshTokens, UserDao users, JwtTokens tokens,
                       ApplicationEventPublisher events) {
        this.refreshTokens = refreshTokens;
        this.users = users;
        this.tokens = tokens;
        this.events = events;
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
        String sessionId = UUID.randomUUID().toString();
        String refresh = issueRefresh(userId, sessionId, now);
        return new Session(Long.toString(userId), tokens.access(userId, sessionId, now).getTokenValue(), refresh);
    }

    /**
     * Refresh Token을 새 토큰으로 바꿉니다. 바꾼 토큰도 {@link #ROTATION_GRACE} 동안은 다시 받아 새 토큰을 줍니다.
     * 브라우저가 응답을 받기 전에 새로고침하면 새 쿠키를 받지 못해 옛 토큰을 다시 보내기 때문입니다.
     * 유예로 받은 요청마다 토큰이 하나씩 늘어나며(어느 응답의 쿠키가 남을지 알 수 없음), 그중 하나가 쓰이면 나머지도 바꾼
     * 것으로 봅니다. 그 밖의 재사용은 세션 전체를 폐기하고 그 세션의 채팅 연결도 끊습니다({@link LogoutEvent}).
     */
    // The session revocation below must commit even though the request ends with 401.
    @Transactional(noRollbackFor = RefreshTokenReusedException.class)
    public Session rotate(String refreshToken) {
        Jwt jwt = decodeRefresh(refreshToken);
        long userId = Long.parseLong(jwt.getSubject());
        String sessionId = jwt.getClaimAsString(JwtTokens.SESSION_ID);
        // 회원 행 잠금이 이 회원의 갱신·로그아웃·탈퇴를 줄 세웁니다. 스냅숏은 잠근 뒤의 첫 조회에서 생기므로 최신 토큰을 봅니다.
        lockUser(userId);
        List<RefreshTokenRow> rows = refreshTokens.findBySession(userId, sessionId, ROTATION_GRACE.toSeconds());
        String tokenHash = hash(refreshToken);
        RefreshTokenRow current = rows.stream().filter(row -> row.getTokenHash().equals(tokenHash))
                .filter(RefreshTokenRow::isUsable).findFirst().orElse(null);
        if (current == null) {
            // Rotated out before the grace period, or logged out: revoke the whole session.
            refreshTokens.deleteBySession(userId, sessionId);
            events.publishEvent(new LogoutEvent(sessionId));
            log.warn("Refresh token reuse detected for user {}; session revoked", userId);
            throw new RefreshTokenReusedException();
        }
        if (!current.isRotated()) {
            retire(rows);
        }
        Instant now = Instant.now();
        String rotated = issueRefresh(userId, sessionId, now);
        return new Session(Long.toString(userId), tokens.access(userId, sessionId, now).getTokenValue(), rotated);
    }

    /** 쓰이던 토큰을 모두 바꾼 것으로 표시하고, 그전에 바꾼 토큰은 지웁니다. 유예는 바로 앞 토큰에만 있습니다. */
    private void retire(List<RefreshTokenRow> rows) {
        List<Long> older = rows.stream().filter(RefreshTokenRow::isRotated).map(RefreshTokenRow::getTokenId).toList();
        if (!older.isEmpty()) {
            refreshTokens.deleteByIds(older);
        }
        refreshTokens.markRotated(rows.stream().filter(row -> !row.isRotated()).map(RefreshTokenRow::getTokenId)
                .toList());
    }

    /** 현재 로그인 세션만 끝냅니다. 커밋되면 그 세션의 채팅 연결을 끊도록 {@link LogoutEvent}를 남깁니다. */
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
            String sessionId = jwt.getClaimAsString(JwtTokens.SESSION_ID);
            refreshTokens.deleteBySession(userId, sessionId);
            events.publishEvent(new LogoutEvent(sessionId));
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
