package com.masil.auth.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.masil.auth.dao.RefreshTokenDao;
import com.masil.auth.dto.Session;
import com.masil.global.security.JwtTokens;
import com.masil.member.dao.MemberDao;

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

    @Transactional
    public Session rotate(String refreshToken) {
        Jwt jwt = decodeRefresh(refreshToken);
        long memberId = Long.parseLong(jwt.getSubject());
        lockMember(memberId);
        int removed = refreshTokens.deleteActiveByHash(hash(refreshToken), memberId);
        if (removed != 1) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        Instant now = Instant.now();
        String rotated = issueRefresh(memberId, jwt.getClaimAsString("sid"), now);
        return new Session(Long.toString(memberId), tokens.access(memberId, now).getTokenValue(), rotated);
    }

    @Transactional
    public void logout(String refreshToken, String expectedMemberId) {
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
            refreshTokens.deleteBySession(memberId, jwt.getClaimAsString("sid"));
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
}
