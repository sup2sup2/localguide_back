package com.masil.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;

import com.masil.auth.dto.Session;
import com.masil.auth.service.AuthService;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.masil.user.service.UserService;

/** 회전 직후의 재사용 유예를 실제 MySQL로 돌려 봅니다. 테스트 DB(MASIL_DB_PORT=23306)에서만 돌립니다. */
@SpringBootTest(properties = "masil.auth.jwt-secret=YWJjZGVmZ2hpamtsbW5vcHFyc3R1dnd4eXphYmNkZWY=")
@ActiveProfiles("local")
@EnabledIfEnvironmentVariable(named = "MASIL_RUN_MYSQL_TESTS", matches = "true")
// Without an explicit port the local profile falls back to the development DB, which these tests write to.
@EnabledIfEnvironmentVariable(named = "MASIL_DB_PORT", matches = "\\d+")
class RefreshTokenGraceTest {
    @Autowired
    UserService users;

    @Autowired
    AuthService sessions;

    @Autowired
    JdbcClient jdbc;

    private final List<Long> userIds = new ArrayList<>();
    private long userId;
    private String login;

    @BeforeEach
    void signIn() {
        LocalDateTime now = LocalDateTime.now();
        userId = users.signUp("google", UUID.randomUUID().toString(), "유예회원", now, now).getUserId();
        userIds.add(userId);
        login = sessions.start(userId);
    }

    @AfterEach
    void cleanUp() {
        userIds.forEach(id -> jdbc.sql("DELETE FROM users WHERE user_id = :id").param("id", id).update());
    }

    /** 새 쿠키를 받지 못한 브라우저가 옛 토큰을 다시 보냅니다. 두 응답 중 어느 쪽 쿠키가 남아도 이어서 쓸 수 있습니다. */
    @Test
    void tokenRotatedJustNowIsAcceptedAgain() {
        String lost = refresh(login);
        String received = refresh(login);
        assertThat(received).isNotEqualTo(lost);
        assertThat(users.getWithdrawalPreview(userId).getRefreshTokens()).isEqualTo(1);

        String next = refresh(received);
        refresh(refresh(next));
    }

    @Test
    void eitherResponseOfTwoTabsKeepsTheSession() {
        String first = refresh(login);
        String second = refresh(login);
        String next = refresh(first);
        // 거의 같은 때에 떠난 요청이면 다른 응답의 토큰도 받아 줍니다.
        refresh(second);
        refresh(next);
    }

    @Test
    void reuseAfterGraceRevokesTheWholeSession() {
        String otherDevice = sessions.start(userId);
        String current = refresh(login);
        passGrace();

        assertReused(login);

        assertReused(current);
        refresh(otherDevice);
    }

    /** 받지 못한 응답의 토큰도, 다른 응답의 토큰이 쓰인 뒤 유예가 지나면 재사용으로 봅니다. */
    @Test
    void siblingTokenIsRetiredOnceTheOtherIsUsed() {
        String lost = refresh(login);
        String current = refresh(refresh(login));
        passGrace();

        assertReused(lost);
        assertReused(current);
    }

    @Test
    void onlyThePreviousTokenHasGrace() {
        String second = refresh(login);
        String third = refresh(second);

        assertReused(login);
        assertReused(third);
    }

    /** 유예는 처음 바꾼 때부터 셉니다. 다시 보낸다고 늘어나지 않습니다. */
    @Test
    void graceIsNotExtendedByReuse() {
        refresh(login);
        jdbc.sql("UPDATE refresh_tokens SET rotated_at = rotated_at - INTERVAL 6 SECOND WHERE user_id = :id")
                .param("id", userId).update();
        refresh(login);
        jdbc.sql("UPDATE refresh_tokens SET rotated_at = rotated_at - INTERVAL 6 SECOND WHERE user_id = :id")
                .param("id", userId).update();
        assertReused(login);
    }

    @Test
    void graceNeverRevivesALoggedOutOrWithdrawnSession() {
        String current = refresh(login);
        sessions.logout(current, null);
        assertReused(login);
        assertReused(current);

        // 새 쿠키를 받지 못해 옛 토큰으로 로그아웃해도 세션 전체가 끝납니다.
        String again = sessions.start(userId);
        String unseen = refresh(again);
        sessions.logout(again, null);
        assertReused(again);
        assertReused(unseen);

        String last = sessions.start(userId);
        refresh(last);
        users.withdraw(userId);
        assertThatThrownBy(() -> sessions.rotate(last)).isInstanceOfSatisfying(BusinessException.class,
                ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.UNAUTHORIZED));
        assertThat(rows()).isZero();
    }

    @Test
    void concurrentRequestsWithTheSameTokenAllSucceed() {
        for (int round = 0; round < 5; round++) {
            String shared = sessions.start(userId);
            List<String> issued = IntStream.range(0, 8)
                    .mapToObj(i -> CompletableFuture.supplyAsync(() -> refresh(shared))).toList().stream()
                    .map(CompletableFuture::join).toList();
            assertThat(issued).doesNotHaveDuplicates();
            refresh(issued.get(round));
        }
    }

    /** 로그아웃과 갱신이 겹치면, 어느 쪽이 먼저든 로그아웃한 뒤에는 쓸 수 있는 토큰이 남지 않습니다. */
    @Test
    void logoutWinsOverConcurrentRefresh() {
        for (int round = 0; round < 10; round++) {
            String token = sessions.start(userId);
            refresh(token);
            var refreshing = IntStream.range(0, 4).mapToObj(i -> CompletableFuture.runAsync(() -> {
                try {
                    sessions.rotate(token);
                } catch (BusinessException expected) {
                    // 로그아웃이 먼저 끝났습니다.
                }
            })).toList();
            sessions.logout(token, null);
            refreshing.forEach(CompletableFuture::join);
            // 남은 하나는 다른 로그인 세션입니다.
            assertThat(rows()).isEqualTo(1);
        }
    }

    @Test
    void onlyHashesAreStored() {
        String next = refresh(login);
        assertThat(jdbc.sql("SELECT token_hash FROM refresh_tokens WHERE user_id = :id").param("id", userId)
                .query(String.class).list()).isNotEmpty().allMatch(hash -> hash.matches("[0-9a-f]{64}"))
                .doesNotContain(login, next);
    }

    private String refresh(String token) {
        Session session = sessions.rotate(token);
        assertThat(session.getUserId()).isEqualTo(Long.toString(userId));
        assertThat(session.getAccessToken()).isNotBlank();
        return session.getRefreshToken();
    }

    private void assertReused(String token) {
        assertThatThrownBy(() -> sessions.rotate(token)).isInstanceOfSatisfying(BusinessException.class,
                ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.REFRESH_TOKEN_REUSED));
    }

    private void passGrace() {
        jdbc.sql("UPDATE refresh_tokens SET rotated_at = rotated_at - INTERVAL 11 SECOND WHERE user_id = :id")
                .param("id", userId).update();
    }

    private long rows() {
        return jdbc.sql("SELECT COUNT(*) FROM refresh_tokens WHERE user_id = :id").param("id", userId)
                .query(Long.class).single();
    }
}
