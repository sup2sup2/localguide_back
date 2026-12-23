package com.masil.user;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import com.masil.auth.service.AuthService;
import com.masil.auth.service.SignupService;
import com.masil.auth.support.SignupSession;
import com.masil.user.dao.UserDao;
import com.masil.user.service.UserService;

/**
 * 같은 이름의 회원이 많을 때와 동시에 가입할 때의 닉네임을 실제 MySQL로 확인합니다.
 * 가입 동의(SignupService)처럼 READ COMMITTED 트랜잭션 안에서 부릅니다. 테스트 DB(MASIL_DB_PORT=23306)에서만 돌립니다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties =
        "masil.auth.jwt-secret=YWJjZGVmZ2hpamtsbW5vcHFyc3R1dnd4eXphYmNkZWY=")
@ActiveProfiles("local")
@EnabledIfEnvironmentVariable(named = "MASIL_RUN_MYSQL_TESTS", matches = "true")
// Without an explicit port the local profile falls back to the development DB, which these tests write to.
@EnabledIfEnvironmentVariable(named = "MASIL_DB_PORT", matches = "\\d+")
class SignUpConcurrencyTest {
    private static final String BASE = "가입시험닉네임일이삼사오";

    @Autowired
    UserService users;

    @Autowired
    SignupService signups;

    @Autowired
    SignupSession signupSession;

    @Autowired
    AuthService sessions;

    @Autowired
    UserDao userDao;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PlatformTransactionManager transactionManager;

    private final String run = UUID.randomUUID().toString();
    private TransactionTemplate transactions;

    @BeforeEach
    void setUp() {
        transactions = new TransactionTemplate(transactionManager);
        transactions.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    @AfterEach
    void cleanUp() {
        jdbc.sql("DELETE FROM users WHERE provider_user_id LIKE :run").param("run", run + "%").update();
    }

    /** 이미 1,000명이 있어도 번호마다 INSERT를 실패해 보지 않습니다. 빈 번호가 있으면 그것부터 씁니다. */
    @Test
    void thousandthMemberWithTheSameNameSignsUpWithOneInsert() {
        insertMembers(1_000);
        long failedBefore = usersAutoIncrement();
        long startedAt = System.nanoTime();
        assertThat(signUp(BASE)).isEqualTo(BASE.substring(0, 7) + "#1000");
        assertThat(Duration.ofNanos(System.nanoTime() - startedAt)).isLessThan(Duration.ofMillis(500));
        // 실패한 INSERT도 회원 번호를 하나씩 씁니다.
        assertThat(usersAutoIncrement() - failedBefore).isEqualTo(2);

        jdbc.sql("DELETE FROM users WHERE nickname = :name").param("name", BASE.substring(0, 9) + "#57").update();
        assertThat(signUp(BASE)).isEqualTo(BASE.substring(0, 9) + "#57");
    }

    /** 이름의 %, _, #은 닉네임에서 빠지므로 다른 이름의 번호를 세거나 형식을 어기지 않습니다. */
    @Test
    void wildcardsInTheProfileNameAreDropped() {
        assertThat(signUp("가%입_시#험9")).isEqualTo("가입시험9");
        assertThat(signUp("가입시험99")).isEqualTo("가입시험99");
        assertThat(signUp("가%입_시#험9")).isEqualTo("가입시험9#1");
        assertThat(signUp("가입시험9%")).isEqualTo("가입시험9#2");
        assertThat(signUp("%_#")).startsWith("마실회원");
    }

    /** 처음 쓰는 이름, 이미 있는 이름, 번호 자릿수가 바뀌는 때 모두 열 명이 함께 가입해도 성공합니다. */
    @Test
    void tenPeopleWithTheSameNameSignUpTogether() throws Exception {
        List<String> nicknames = new ArrayList<>();
        for (int round = 0; round < 12; round++) {
            nicknames.addAll(together(IntStream.range(0, 10).mapToObj(i -> UUID.randomUUID().toString()).toList()));
        }
        assertThat(nicknames).hasSize(120).doesNotHaveDuplicates().allMatch(name -> name.length() <= 12);
        assertThat(nicknames).contains(BASE, BASE.substring(0, 10) + "#1", BASE.substring(0, 9) + "#10",
                BASE.substring(0, 8) + "#119");
    }

    /** 같은 이름이 0명, 3명, 1,000명일 때 열 명이 함께 가입 동의를 마칩니다. 회원과 로그인 세션은 하나씩만 생깁니다. */
    @Test
    void agreementsAtTheSameTimeAllSucceedHoweverManyShareTheName() throws Exception {
        for (int existing : new int[] {0, 3, 1_000}) {
            for (int round = 0; round < 5; round++) {
                cleanUp();
                insertMembers(existing);
                agreeTogether(IntStream.range(0, 10).mapToObj(i -> signups).toList(), existing);
            }
        }
    }

    /** 서버가 여러 대라 줄을 세우지 못해 교착해도, 다시 해서 모두 가입합니다. */
    @Test
    void deadlockedAgreementsAreRetried() throws Exception {
        for (int existing : new int[] {0, 3}) {
            for (int round = 0; round < 10; round++) {
                cleanUp();
                insertMembers(existing);
                agreeTogether(IntStream.range(0, 4).mapToObj(i -> new SignupService(new UserService(userDao, null, null,
                        null, null, null), sessions, signupSession, transactionManager)).toList(), existing);
            }
        }
    }

    private void agreeTogether(List<SignupService> servers, int existing) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        List<Long> created = new ArrayList<>();
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var agreements = servers.stream().map(server -> CompletableFuture.supplyAsync(() -> {
                var request = new MockHttpServletRequest();
                signupSession.start(request, "google", run + "-" + UUID.randomUUID(), BASE);
                try {
                    start.await();
                } catch (InterruptedException ex) {
                    throw new IllegalStateException(ex);
                }
                return Long.parseLong(server.agree(request, true, true).orElseThrow().getUserId());
            }, pool)).toList();
            start.countDown();
            for (var agreement : agreements) {
                created.add(agreement.get(30, TimeUnit.SECONDS));
            }
        }
        assertThat(created).doesNotHaveDuplicates();
        assertThat(jdbc.sql("SELECT COUNT(*) FROM users WHERE provider_user_id LIKE :run").param("run", run + "%")
                .query(Integer.class).single()).isEqualTo(existing + servers.size());
        assertThat(jdbc.sql("SELECT COUNT(*) FROM refresh_tokens WHERE user_id IN (:ids)").param("ids", created)
                .query(Integer.class).single()).isEqualTo(servers.size());
    }

    private void insertMembers(int count) {
        if (count == 0) {
            return;
        }
        jdbc.sql("""
                INSERT INTO users (provider, provider_user_id, nickname, terms_agreed_at, privacy_agreed_at)
                WITH RECURSIVE n (i) AS (SELECT 0 UNION ALL SELECT i + 1 FROM n WHERE i < :last)
                SELECT 'GOOGLE', CONCAT(:run, '-', i),
                       IF(i = 0, :base, CONCAT(LEFT(:base, 11 - CHAR_LENGTH(i)), '#', i)), NOW(), NOW()
                FROM n
                """).param("run", run).param("base", BASE).param("last", count - 1).update();
    }

    /** 뒤만 다른 긴 이름은 줄이면 같아져 같은 번호를 두고 겹칩니다. */
    @Test
    void differentLongNamesWithTheSameBeginningSignUpTogether() throws Exception {
        signUp(BASE);
        signUp(BASE.substring(0, 11) + "육");
        CountDownLatch start = new CountDownLatch(1);
        List<String> nicknames = new ArrayList<>();
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var signUps = IntStream.range(0, 30).mapToObj(i -> CompletableFuture.supplyAsync(() -> {
                try {
                    start.await();
                } catch (InterruptedException ex) {
                    throw new IllegalStateException(ex);
                }
                return signUp(i % 2 == 0 ? BASE : BASE.substring(0, 11) + "육");
            }, pool)).toList();
            start.countDown();
            for (var signUp : signUps) {
                nicknames.add(signUp.get(20, TimeUnit.SECONDS));
            }
        }
        assertThat(nicknames).hasSize(30).doesNotHaveDuplicates().allMatch(name -> name.length() <= 12);
    }

    /** 같은 소셜 계정의 요청이 겹치면 회원은 하나입니다. */
    @Test
    void sameAccountSigningUpTogetherGetsOneMember() throws Exception {
        signUp(BASE);
        for (int round = 0; round < 10; round++) {
            assertThat(together(java.util.Collections.nCopies(5, "same-" + round)).stream().distinct()).hasSize(1);
        }
    }

    private List<String> together(List<String> accounts) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        List<String> nicknames = new ArrayList<>();
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var signUps = accounts.stream().map(account -> CompletableFuture.supplyAsync(() -> {
                try {
                    start.await();
                } catch (InterruptedException ex) {
                    throw new IllegalStateException(ex);
                }
                return signUp(BASE, account);
            }, pool)).toList();
            start.countDown();
            for (var signUp : signUps) {
                nicknames.add(signUp.get(20, TimeUnit.SECONDS));
            }
        }
        return nicknames;
    }

    private String signUp(String profileName) {
        return signUp(profileName, UUID.randomUUID().toString());
    }

    private String signUp(String profileName, String account) {
        LocalDateTime now = LocalDateTime.now();
        return transactions.execute(status -> users.signUp("google", run + "-" + account, profileName, now, now)
                .getNickname());
    }

    /** 회원 한 명을 넣어 보고 지운 뒤 그 번호를 돌려줍니다. */
    private long usersAutoIncrement() {
        String account = run + "-" + UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now();
        long id = users.signUp("google", account, "번호확인" + account.hashCode(), now, now).getUserId();
        jdbc.sql("DELETE FROM users WHERE user_id = :id").param("id", id).update();
        return id;
    }
}
