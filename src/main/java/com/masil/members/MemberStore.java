package com.masil.members;

import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class MemberStore {
    private static final String MEMBERS = "SELECT id, provider, nickname, role FROM member ";
    private final JdbcClient jdbc;

    MemberStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Optional<Member> find(long id) {
        return jdbc.sql(MEMBERS + "WHERE id = :id").param("id", id).query(Member.class).optional();
    }

    Optional<Member> lock(long id) {
        return jdbc.sql(MEMBERS + "WHERE id = :id FOR UPDATE").param("id", id).query(Member.class).optional();
    }

    Optional<Member> forProvider(String provider, String providerId) {
        return jdbc.sql(MEMBERS + "WHERE provider = :provider AND provider_user_id = :providerId")
                .param("provider", provider).param("providerId", providerId).query(Member.class).optional();
    }

    void create(String provider, String providerId, String nickname) {
        jdbc.sql("INSERT INTO member (provider, provider_user_id, nickname) VALUES (:provider, :providerId, :nickname)")
                .param("provider", provider).param("providerId", providerId).param("nickname", nickname).update();
    }

    void rename(long id, String nickname) {
        jdbc.sql("UPDATE member SET nickname = :nickname WHERE id = :id")
                .param("nickname", nickname).param("id", id).update();
    }

    int delete(long id) {
        return jdbc.sql("DELETE FROM member WHERE id = :id").param("id", id).update();
    }

    List<MemberPost> posts(long id) {
        return jdbc.sql("SELECT id, title, visible FROM local_post WHERE member_id = :id ORDER BY created_at DESC, id DESC")
                .param("id", id).query(MemberPost.class).list();
    }

    WithdrawalCounts withdrawalCounts(long id) {
        return jdbc.sql("""
                SELECT (SELECT COUNT(*) FROM local_post WHERE member_id = :id) AS recommendations,
                       (SELECT COUNT(*) FROM refresh_token WHERE member_id = :id) AS refresh_tokens
                """).param("id", id).query(WithdrawalCounts.class).single();
    }

    record Member(long id, String provider, String nickname, String role) {}
    record MemberPost(long id, String title, boolean visible) {}
    record WithdrawalCounts(long recommendations, long refreshTokens) {}
}
