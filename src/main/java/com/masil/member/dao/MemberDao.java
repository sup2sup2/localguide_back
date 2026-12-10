package com.masil.member.dao;

import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.masil.member.domain.Member;
import com.masil.member.dto.MemberPostResponse;
import com.masil.member.dto.WithdrawalCounts;

@Repository
public class MemberDao {
    private static final String MEMBERS = "SELECT id, provider, nickname, role FROM member ";
    private final JdbcClient jdbc;

    public MemberDao(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Member> find(long id) {
        return jdbc.sql(MEMBERS + "WHERE id = :id").param("id", id).query(Member.class).optional();
    }

    public Optional<Member> lock(long id) {
        return jdbc.sql(MEMBERS + "WHERE id = :id FOR UPDATE").param("id", id).query(Member.class).optional();
    }

    public Optional<Member> forProvider(String provider, String providerId) {
        return jdbc.sql(MEMBERS + "WHERE provider = :provider AND provider_user_id = :providerId")
                .param("provider", provider).param("providerId", providerId).query(Member.class).optional();
    }

    public void create(String provider, String providerId, String nickname) {
        jdbc.sql("INSERT INTO member (provider, provider_user_id, nickname) VALUES (:provider, :providerId, :nickname)")
                .param("provider", provider).param("providerId", providerId).param("nickname", nickname).update();
    }

    public void rename(long id, String nickname) {
        jdbc.sql("UPDATE member SET nickname = :nickname WHERE id = :id")
                .param("nickname", nickname).param("id", id).update();
    }

    public int delete(long id) {
        return jdbc.sql("DELETE FROM member WHERE id = :id").param("id", id).update();
    }

    public List<MemberPostResponse> posts(long id) {
        return jdbc.sql("SELECT id, title, visible FROM local_post WHERE member_id = :id ORDER BY created_at DESC, id DESC")
                .param("id", id).query(MemberPostResponse.class).list();
    }

    public WithdrawalCounts withdrawalCounts(long id) {
        return jdbc.sql("""
                SELECT (SELECT COUNT(*) FROM local_post WHERE member_id = :id) AS recommendations,
                       (SELECT COUNT(*) FROM refresh_token WHERE member_id = :id) AS refresh_tokens
                """).param("id", id).query(WithdrawalCounts.class).single();
    }
}
