package com.masil.auth.dao;

import java.sql.Timestamp;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class RefreshTokenDao {
    private final JdbcClient jdbc;

    public RefreshTokenDao(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void deleteExpired(long memberId) {
        jdbc.sql("DELETE FROM refresh_token WHERE member_id = :id AND expires_at <= CURRENT_TIMESTAMP")
                .param("id", memberId).update();
    }

    public int deleteActiveByHash(String tokenHash, long memberId) {
        return jdbc.sql("""
                DELETE FROM refresh_token
                WHERE token_hash = :hash AND member_id = :id AND expires_at > CURRENT_TIMESTAMP
                """).param("hash", tokenHash).param("id", memberId).update();
    }

    public void deleteBySession(long memberId, String sessionId) {
        jdbc.sql("DELETE FROM refresh_token WHERE member_id = :id AND session_id = :sessionId")
                .param("id", memberId).param("sessionId", sessionId).update();
    }

    public void insert(String tokenHash, String sessionId, long memberId, Timestamp expiresAt) {
        jdbc.sql("INSERT INTO refresh_token (token_hash, session_id, member_id, expires_at) VALUES (:hash, :sid, :id, :expiry)")
                .param("hash", tokenHash).param("sid", sessionId).param("id", memberId)
                .param("expiry", expiresAt).update();
    }
}
