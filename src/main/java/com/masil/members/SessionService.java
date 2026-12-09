package com.masil.members;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class SessionService {
    private final JdbcClient jdbc;
    private final MemberStore members;
    private final JwtTokens tokens;
    private final JwtDecoder refreshDecoder;

    SessionService(JdbcClient jdbc, MemberStore members, JwtTokens tokens) {
        this.jdbc = jdbc;
        this.members = members;
        this.tokens = tokens;
        refreshDecoder = tokens.decoder("refresh");
    }

    @Transactional
    String start(long memberId) {
        lockMember(memberId);
        jdbc.sql("DELETE FROM refresh_token WHERE member_id = :id AND expires_at <= CURRENT_TIMESTAMP")
                .param("id", memberId).update();
        return issueRefresh(memberId, UUID.randomUUID().toString(), Instant.now());
    }

    @Transactional
    Session rotate(String refreshToken) {
        Jwt jwt = decodeRefresh(refreshToken);
        long memberId = Long.parseLong(jwt.getSubject());
        lockMember(memberId);
        int removed = jdbc.sql("""
                DELETE FROM refresh_token
                WHERE token_hash = :hash AND member_id = :id AND expires_at > CURRENT_TIMESTAMP
                """).param("hash", hash(refreshToken)).param("id", memberId).update();
        if (removed != 1) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        Instant now = Instant.now();
        String rotated = issueRefresh(memberId, jwt.getClaimAsString("sid"), now);
        return new Session(Long.toString(memberId), tokens.access(memberId, now).getTokenValue(), rotated);
    }

    @Transactional
    void logout(String refreshToken, String expectedMemberId) {
        Jwt jwt;
        try {
            jwt = decodeRefresh(refreshToken);
        } catch (ResponseStatusException ex) {
            return;
        }
        if (expectedMemberId != null && !expectedMemberId.equals(jwt.getSubject())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        long memberId = Long.parseLong(jwt.getSubject());
        if (members.lock(memberId).isPresent()) {
            jdbc.sql("DELETE FROM refresh_token WHERE member_id = :id AND session_id = :sessionId")
                    .param("id", memberId).param("sessionId", jwt.getClaimAsString("sid")).update();
        }
    }

    private void lockMember(long memberId) {
        members.lock(memberId).orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
    }

    private Jwt decodeRefresh(String token) {
        if (token == null || token.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        try {
            return refreshDecoder.decode(token);
        } catch (JwtException ex) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
    }

    private String issueRefresh(long memberId, String sessionId, Instant now) {
        Jwt jwt = tokens.refresh(memberId, sessionId, now);
        jdbc.sql("INSERT INTO refresh_token (token_hash, session_id, member_id, expires_at) VALUES (:hash, :sid, :id, :expiry)")
                .param("hash", hash(jwt.getTokenValue())).param("sid", sessionId).param("id", memberId)
                .param("expiry", Timestamp.from(jwt.getExpiresAt())).update();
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

    record Session(String memberId, String accessToken, String refreshToken) {}
}
