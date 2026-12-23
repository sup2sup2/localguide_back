package com.masil.payment;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.stream.IntStream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.core.task.TaskExecutor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.util.ReflectionTestUtils;

import com.masil.auth.service.AuthService;
import com.masil.payment.service.SettlementService;
import com.masil.user.service.UserService;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** 참가비 결제와 환불을 실제 서버·MySQL과 가짜 토스 서버로 돌려 봅니다. 테스트 DB(MASIL_DB_PORT=23306)에서만 돌립니다. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "masil.auth.jwt-secret=YWJjZGVmZ2hpamtsbW5vcHFyc3R1dnd4eXphYmNkZWY=",
        "masil.toss.client-key=test_ck_fake", "masil.toss.secret-key=test_sk_fake"})
@ActiveProfiles("local")
@EnabledIfEnvironmentVariable(named = "MASIL_RUN_MYSQL_TESTS", matches = "true")
// Without an explicit port the local profile falls back to the development DB, which these tests write to.
@EnabledIfEnvironmentVariable(named = "MASIL_DB_PORT", matches = "\\d+")
class PaymentApiTest {
    private static final FakeToss TOSS = new FakeToss();
    private static final int FEE = 5000;
    private static final String RECRUITS = "/api/v1/guide-recruits";
    private static final String PAYMENTS = "/api/v1/payments";

    @LocalServerPort
    int port;

    @Autowired
    UserService users;

    @Autowired
    AuthService sessions;

    @Autowired
    SettlementService settlements;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    ObjectMapper json;

    @Autowired
    ApplicationContext context;

    private final HttpClient http = HttpClient.newHttpClient();
    private final List<Long> userIds = new ArrayList<>();
    private final List<String> recruitIds = new ArrayList<>();
    private final List<String> orderIds = new ArrayList<>();
    private String guide;

    @DynamicPropertySource
    static void toss(DynamicPropertyRegistry registry) {
        registry.add("masil.toss.base-url", TOSS::baseUrl);
    }

    @BeforeEach
    void setUp() {
        TOSS.reset();
        long guideId = newUser("가이드");
        LocalDateTime now = LocalDateTime.now();
        jdbc.sql("INSERT INTO local_verifications (user_id, region_code, verified_at, expires_at)"
                        + " VALUES (:id, '11110', :now, :end)")
                .param("id", guideId).param("now", now).param("end", now.plusDays(90)).update();
        guide = token(guideId);
    }

    @AfterEach
    void cleanUp() {
        // 결제 기록은 회원이 지워져도 남으므로 주문번호로, 그룹방은 모집 글이 지워지면 recruit_id가 비므로 room_key로 지웁니다.
        orderIds.forEach(id -> jdbc.sql("DELETE FROM payments WHERE order_id = :id").param("id", id).update());
        recruitIds.forEach(id -> jdbc.sql("DELETE FROM chat_rooms WHERE room_key = :key").param("key", "group:" + id)
                .update());
        userIds.forEach(id -> jdbc.sql("DELETE FROM users WHERE user_id = :id").param("id", id).update());
    }

    @Test
    void approvedApplicantPaysOnceForTheRecruitFee() throws Exception {
        String recruit = recruit(FEE);
        String traveler = token(newUser("여행자"));
        String application = join(recruit, traveler);

        JsonNode order = order(traveler, application);
        String orderId = order.path("orderId").asString();
        assertThat(order.path("amount").asInt()).isEqualTo(FEE);
        assertThat(order.path("orderName").asString()).isEqualTo("북촌 산책");
        assertThat(order.path("clientKey").asString()).isEqualTo("test_ck_fake");
        // 결제창을 다시 열어도 주문은 하나입니다.
        assertThat(order(traveler, application).path("orderId").asString()).isEqualTo(orderId);

        // 금액을 바꾸거나 남의 주문을 승인할 수 없고, 토스를 부르지도 않습니다.
        assertError(confirm(traveler, orderId, 100), 400, "INVALID_REQUEST");
        assertError(confirm(token(newUser("남")), orderId, FEE), 404, "NOT_FOUND");
        assertError(confirm(null, orderId, FEE), 401, "UNAUTHORIZED");
        assertThat(TOSS.approvals).hasValue(0);

        JsonNode paid = data(confirm(traveler, orderId, FEE));
        assertThat(paid.path("status").asString()).isEqualTo("PAID");
        assertThat(paid.path("method").asString()).isEqualTo("카드");
        assertThat(paid.path("receiptUrl").asString()).isEqualTo("https://example.test/receipt");
        // 토스가 준 시각(UTC 03:04:05)을 한국 시간으로 저장합니다.
        assertThat(paid.path("approvedAt").asString()).isEqualTo("2026-12-21T12:04:05");

        // 결과 화면을 새로 고쳐도 같은 결과이고 다시 결제되지 않습니다.
        assertThat(data(confirm(traveler, orderId, FEE)).path("status").asString()).isEqualTo("PAID");
        assertThat(TOSS.approvals).hasValue(1);
        assertError(openOrder(traveler, application), 409, "ALREADY_PAID");

        assertThat(data(send("GET", RECRUITS + "/" + recruit + "/applications", guide, null)).path(0)
                .path("paymentStatus").asString()).isEqualTo("PAID");
        assertThat(data(send("GET", RECRUITS + "/" + recruit, traveler, null)).path("myApplication")
                .path("paymentStatus").asString()).isEqualTo("PAID");
        JsonNode mine = data(send("GET", "/api/v1/users/me/applications", traveler, null)).path(0);
        assertThat(mine.path("paymentStatus").asString()).isEqualTo("PAID");
        assertThat(mine.path("feeAmount").asInt()).isEqualTo(FEE);
        JsonNode history = data(send("GET", "/api/v1/users/me/payments", traveler, null));
        assertThat(history.size()).isEqualTo(1);
        assertThat(history.path(0).path("recruitId").asString()).isEqualTo(recruit);
        assertThat(data(send("GET", "/api/v1/users/me/payments", guide, null)).size()).isZero();
    }

    @Test
    void onlyMyApprovedApplicationOfAnActivePaidRecruitCanBePaid() throws Exception {
        String recruit = recruit(FEE);
        String traveler = token(newUser("여행자"));
        String application = apply(recruit, traveler);
        assertError(openOrder(traveler, application), 409, "PAYMENT_NOT_ALLOWED");
        approve(application);
        assertError(openOrder(guide, application), 404, "NOT_FOUND");
        assertError(send("POST", PAYMENTS, null, "{\"applicationId\":\"" + application + "\"}"), 401, "UNAUTHORIZED");
        assertError(send("POST", PAYMENTS, traveler, "{}"), 400, "INVALID_REQUEST");

        assertError(openOrder(traveler, join(recruit(0), traveler)), 409, "PAYMENT_NOT_ALLOWED");

        String orderId = order(traveler, application).path("orderId").asString();
        // 관리자가 숨긴 모집은 주문도 승인도 되지 않습니다.
        hide(recruit, true);
        assertError(openOrder(traveler, application), 404, "NOT_FOUND");
        assertError(confirm(traveler, orderId, FEE), 404, "NOT_FOUND");
        hide(recruit, false);

        // 주문을 만든 뒤 신청이 취소됐으면 승인하지 않습니다.
        data(send("DELETE", RECRUITS + "/" + recruit + "/applications/me", traveler, null));
        assertError(confirm(traveler, orderId, FEE), 409, "PAYMENT_NOT_ALLOWED");
        String other = token(newUser("동행자"));
        String otherOrder = order(other, join(recruit, other)).path("orderId").asString();
        startMeeting(recruit);
        assertError(confirm(other, otherOrder, FEE), 409, "RECRUIT_NOT_OPEN");
        assertThat(TOSS.approvals).hasValue(0);
    }

    @Test
    void cancelingBeforeTheMeetingRefundsAndAllowsPayingAgain() throws Exception {
        String recruit = recruit(FEE);
        String traveler = token(newUser("여행자"));
        String application = join(recruit, traveler);
        String first = pay(traveler, application);

        data(send("DELETE", RECRUITS + "/" + recruit + "/applications/me", traveler, null));
        awaitStatus(first, "REFUNDED");
        assertThat(TOSS.status(first)).isEqualTo("CANCELED");
        JsonNode refunded = data(send("GET", "/api/v1/users/me/payments", traveler, null)).path(0);
        assertThat(refunded.path("cancelReason").asString()).isEqualTo("참여 신청 취소");
        assertThat(refunded.path("refundedAt").asString()).isEqualTo("2026-12-22T01:00:00");
        // 환불한 결제를 다시 승인할 수 없습니다.
        assertThat(data(confirm(traveler, first, FEE)).path("status").asString()).isEqualTo("REFUNDED");

        assertThat(join(recruit, traveler)).isEqualTo(application);
        String second = pay(traveler, application);
        assertThat(second).isNotEqualTo(first);

        // 모임이 시작한 뒤에 취소하면 돌려주지 않습니다.
        startMeeting(recruit);
        data(send("DELETE", RECRUITS + "/" + recruit + "/applications/me", traveler, null));
        assertThat(status(second)).isEqualTo("PAID");
        assertThat(TOSS.cancels).hasValue(1);
    }

    @Test
    void cancelingTheRecruitRefundsEveryPayer() throws Exception {
        String recruit = recruit(FEE);
        List<String> orders = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            String traveler = token(newUser("여행자"));
            orders.add(pay(traveler, join(recruit, traveler)));
        }
        String unpaid = token(newUser("미결제"));
        String unpaidOrder = order(unpaid, join(recruit, unpaid)).path("orderId").asString();

        data(send("PATCH", RECRUITS + "/" + recruit + "/cancel", guide, null));
        for (String order : orders) {
            awaitStatus(order, "REFUNDED");
        }
        assertThat(TOSS.cancels).hasValue(3);
        assertError(confirm(unpaid, unpaidOrder, FEE), 409, "RECRUIT_NOT_OPEN");
    }

    @Test
    void withdrawalRefundsUpcomingPaymentsAndKeepsTheRecords() throws Exception {
        // 신청자 탈퇴: 앞으로 할 모임만 환불하고, 이미 시작한 모임의 결제는 그대로 남깁니다.
        String upcoming = recruit(FEE);
        String started = recruit(FEE);
        String leaving = token(newUser("탈퇴자"));
        String staying = token(newUser("여행자"));
        String refunded = pay(leaving, join(upcoming, leaving));
        String kept = pay(leaving, join(started, leaving));
        String others = pay(staying, join(upcoming, staying));
        startMeeting(started);
        data(send("DELETE", "/api/v1/users/me", leaving, null));
        awaitStatus(refunded, "REFUNDED");
        assertThat(status(kept)).isEqualTo("PAID");
        assertThat(status(others)).isEqualTo("PAID");
        assertThat(count("SELECT COUNT(*) FROM payments WHERE user_id IS NULL AND application_id IS NULL"
                + " AND order_id IN ('" + refunded + "','" + kept + "')")).isEqualTo(2);

        // 가이드 탈퇴: 모집 글이 지워져도 받은 참가비를 돌려주고, 낸 사람의 내역에 남습니다.
        data(send("DELETE", "/api/v1/users/me", guide, null));
        awaitStatus(others, "REFUNDED");
        JsonNode mine = data(send("GET", "/api/v1/users/me/payments", staying, null)).path(0);
        assertThat(mine.path("recruitId").isNull()).isTrue();
        assertThat(mine.path("orderName").asString()).isEqualTo("북촌 산책");
        assertThat(mine.path("cancelReason").asString()).isEqualTo("가이드의 탈퇴");
    }

    @Test
    void lostResponseIsNeverTreatedAsFailureOrPaidTwice() throws Exception {
        String traveler = token(newUser("여행자"));
        String application = join(recruit(FEE), traveler);
        String orderId = order(traveler, application).path("orderId").asString();
        TOSS.confirm = FakeToss.Confirm.APPROVE_BUT_LOSE_RESPONSE;
        assertError(confirm(traveler, orderId, FEE), 503, "PAYMENT_UNAVAILABLE");
        assertThat(status(orderId)).isEqualTo("CONFIRMING");
        // 결과를 모르는 동안에는 새로 결제할 수 없습니다.
        assertError(openOrder(traveler, application), 409, "PAYMENT_IN_PROGRESS");

        TOSS.confirm = FakeToss.Confirm.APPROVE;
        assertThat(data(confirm(traveler, orderId, FEE)).path("status").asString()).isEqualTo("PAID");
        assertThat(TOSS.approvals).hasValue(1);
    }

    @Test
    void rejectedCardChargesNothingAndANewOrderIsNeeded() throws Exception {
        String traveler = token(newUser("여행자"));
        String application = join(recruit(FEE), traveler);
        String orderId = order(traveler, application).path("orderId").asString();
        TOSS.confirm = FakeToss.Confirm.REJECT;
        assertError(confirm(traveler, orderId, FEE), 409, "PAYMENT_REJECTED");
        assertThat(status(orderId)).isEqualTo("FAILED");
        TOSS.confirm = FakeToss.Confirm.APPROVE;
        assertError(confirm(traveler, orderId, FEE), 409, "PAYMENT_REJECTED");
        assertThat(data(send("GET", "/api/v1/users/me/payments", traveler, null)).size()).isZero();
        assertThat(pay(traveler, application)).isNotEqualTo(orderId);
        assertThat(TOSS.approvals).hasValue(1);
    }

    /** 토스가 승인하는 동안 신청을 취소하면 PAID로 남지 않고 바로 환불됩니다. */
    @Test
    void cancelingWhileTossApprovesEndsInARefund() throws Exception {
        String recruit = recruit(FEE);
        String traveler = token(newUser("여행자"));
        String orderId = order(traveler, join(recruit, traveler)).path("orderId").asString();
        TOSS.beforeApproval = () -> {
            try {
                data(send("DELETE", RECRUITS + "/" + recruit + "/applications/me", traveler, null));
            } catch (Exception ex) {
                throw new IllegalStateException(ex);
            }
        };
        assertThat(data(confirm(traveler, orderId, FEE)).path("status").asString()).isIn("REFUNDING", "REFUNDED");
        awaitStatus(orderId, "REFUNDED");
        assertThat(TOSS.status(orderId)).isEqualTo("CANCELED");
    }

    /** 토스가 승인하는 동안 가이드가 모집을 취소해도 바로 환불됩니다. */
    @Test
    void cancelingTheRecruitWhileTossApprovesEndsInARefund() throws Exception {
        String recruit = recruit(FEE);
        String traveler = token(newUser("여행자"));
        String orderId = order(traveler, join(recruit, traveler)).path("orderId").asString();
        TOSS.beforeApproval = () -> {
            try {
                data(send("PATCH", RECRUITS + "/" + recruit + "/cancel", guide, null));
            } catch (Exception ex) {
                throw new IllegalStateException(ex);
            }
        };
        assertThat(data(confirm(traveler, orderId, FEE)).path("status").asString()).isIn("REFUNDING", "REFUNDED");
        awaitStatus(orderId, "REFUNDED");
        assertThat(TOSS.status(orderId)).isEqualTo("CANCELED");
        assertThat(TOSS.cancels).hasValue(1);
    }

    /** 토스가 주문과 다른 금액으로 승인하면 받지 않고 돌려줍니다. */
    @Test
    void approvalOfAnotherAmountIsRefunded() throws Exception {
        String traveler = token(newUser("여행자"));
        String orderId = order(traveler, join(recruit(FEE), traveler)).path("orderId").asString();
        TOSS.approvedAmountGap = -1000;
        assertThat(data(confirm(traveler, orderId, FEE)).path("status").asString()).isIn("REFUNDING", "REFUNDED");
        awaitStatus(orderId, "REFUNDED");
        assertThat(TOSS.status(orderId)).isEqualTo("CANCELED");
        assertThat(TOSS.cancels).hasValue(1);
        assertThat(data(send("GET", "/api/v1/users/me/settlements", guide, null)).size()).isZero();
    }

    @Test
    void concurrentConfirmsAndCancelNeverLoseMoney() throws Exception {
        String recruit = recruit(FEE);
        for (int round = 0; round < 5; round++) {
            TOSS.reset();
            String traveler = token(newUser("동시"));
            String orderId = order(traveler, join(recruit, traveler)).path("orderId").asString();
            String body = confirmBody(orderId, FEE);
            List<CompletableFuture<HttpResponse<String>>> calls = new ArrayList<>(IntStream.range(0, 5)
                    .mapToObj(i -> http.sendAsync(request("POST", PAYMENTS + "/confirm", traveler, body),
                            HttpResponse.BodyHandlers.ofString())).toList());
            calls.add(http.sendAsync(request("DELETE", RECRUITS + "/" + recruit + "/applications/me", traveler, null),
                    HttpResponse.BodyHandlers.ofString()));
            assertThat(calls.stream().map(call -> call.join().statusCode())).allMatch(code -> code == 200 || code == 409);

            // 신청은 취소됐으므로, 승인됐다면 반드시 환불되고 아니면 돈이 나가지 않았어야 합니다.
            assertThat(TOSS.approvals.get()).isLessThanOrEqualTo(1);
            if (TOSS.approvals.get() == 1) {
                awaitStatus(orderId, "REFUNDED");
                assertThat(TOSS.status(orderId)).isEqualTo("CANCELED");
            } else {
                assertThat(status(orderId)).isIn("READY", "FAILED");
            }
        }
    }

    @Test
    void unfinishedPaymentsAreSettledLater() throws Exception {
        String recruit = recruit(FEE);
        // 환불 요청이 실패하면 REFUNDING으로 남습니다.
        String refunding = token(newUser("환불"));
        String refundOrder = pay(refunding, join(recruit, refunding));
        TOSS.cancelFailures = 1;
        data(send("DELETE", RECRUITS + "/" + recruit + "/applications/me", refunding, null));
        await(() -> TOSS.cancelFailures == 0);
        // 승인됐지만 응답을 받지 못했고 다시 확인하지도 않았습니다.
        String lost = token(newUser("끊김"));
        String lostOrder = order(lost, join(recruit, lost)).path("orderId").asString();
        TOSS.confirm = FakeToss.Confirm.APPROVE_BUT_LOSE_RESPONSE;
        assertError(confirm(lost, lostOrder, FEE), 503, "PAYMENT_UNAVAILABLE");
        // 토스까지 가지 못했습니다.
        String missing = token(newUser("미도달"));
        String missingOrder = order(missing, join(recruit, missing)).path("orderId").asString();
        TOSS.confirm = FakeToss.Confirm.LOSE_REQUEST;
        assertError(confirm(missing, missingOrder, FEE), 503, "PAYMENT_UNAVAILABLE");

        // 방금 바뀐 결제는 아직 건드리지 않습니다.
        recover();
        assertThat(List.of(status(refundOrder), status(lostOrder), status(missingOrder)))
                .containsExactly("REFUNDING", "CONFIRMING", "CONFIRMING");
        List.of(refundOrder, lostOrder, missingOrder).forEach(id -> jdbc.sql(
                "UPDATE payments SET updated_at = CURRENT_TIMESTAMP - INTERVAL 16 MINUTE WHERE order_id = :id")
                .param("id", id).update());
        recover();
        assertThat(List.of(status(refundOrder), status(lostOrder), status(missingOrder)))
                .containsExactly("REFUNDED", "PAID", "FAILED");
    }

    /** 한 건을 처리하다 예외가 나도 뒤에 있는 다른 회원의 결제와 환불은 마무리합니다. */
    @Test
    void oneBrokenPaymentDoesNotStopTheRecoveryOfOthers() throws Exception {
        String broken = recruit(FEE);
        String brokenOrder = loseResponse(broken);
        // 정산 예정일을 저장할 수 없는 일시입니다. 지금은 API로 넣을 수 없지만 예전에 저장된 글이 있을 수 있습니다.
        jdbc.sql("UPDATE guide_recruits SET meeting_at = '9999-12-30 10:00:00' WHERE recruit_id = :id")
                .param("id", broken).update();
        String recruit = recruit(FEE);
        String lostOrder = loseResponse(recruit);
        TOSS.confirm = FakeToss.Confirm.APPROVE;
        String refunding = token(newUser("환불"));
        String refundOrder = pay(refunding, join(recruit, refunding));
        TOSS.cancelFailures = 1;
        data(send("DELETE", RECRUITS + "/" + recruit + "/applications/me", refunding, null));
        await(() -> TOSS.cancelFailures == 0);

        List<String> orders = List.of(brokenOrder, lostOrder, refundOrder);
        for (int i = 0; i < orders.size(); i++) {
            jdbc.sql("UPDATE payments SET updated_at = CURRENT_TIMESTAMP - INTERVAL :minutes MINUTE WHERE order_id = :id")
                    .param("minutes", 30 - i).param("id", orders.get(i)).update();
        }
        recover();
        assertThat(orders).extracting(this::status).containsExactly("CONFIRMING", "PAID", "REFUNDED");
    }

    /** 한 번에 보는 50건이 모두 계속 실패해도 뒤의 환불과 결제 확인이 막히지 않고, 실패한 것도 다시 시도합니다. */
    @Test
    void paymentsThatKeepFailingDoNotBlockTheOnesBehind() throws Exception {
        LocalDateTime last = LocalDateTime.now().minusMinutes(30).truncatedTo(ChronoUnit.SECONDS);
        for (int i = 0; i < 50; i++) {
            // 뒤의 10건과 막히면 안 되는 결제는 updated_at이 같아, 50건의 경계를 payment_id로만 나눌 수 있습니다.
            LocalDateTime updatedAt = i < 40 ? last.minusMinutes(40 - i) : last;
            String refund = stale("REFUNDING", updatedAt);
            TOSS.addApproved(refund, "key-" + refund, FEE);
            TOSS.refusedCancels.add(refund);
            TOSS.brokenLookups.add(stale("CONFIRMING", updatedAt));
        }
        String refund = stale("REFUNDING", last);
        TOSS.addApproved(refund, "key-" + refund, FEE);
        String missing = stale("CONFIRMING", last);

        recover();
        recover();
        assertThat(status(refund)).isEqualTo("REFUNDED");
        assertThat(status(missing)).isEqualTo("FAILED");
        assertThat(TOSS.refusals.get()).isGreaterThanOrEqualTo(100);

        recover();
        assertThat(TOSS.refusals.get()).isGreaterThanOrEqualTo(200);
        assertThat(TOSS.cancels).hasValue(1);
    }

    /** 토스가 느려 환불 스레드가 막혀 있어도 정산은 제 시각에 돕니다. */
    @Test
    void settlementDoesNotWaitForSlowRefunds() throws Exception {
        String recruit = recruit(FEE);
        String traveler = token(newUser("여행자"));
        String orderId = pay(traveler, join(recruit, traveler));
        makeDue(orderId);
        String scheduler = SettlementService.class.getMethod("settleDue").getAnnotation(Scheduled.class).scheduler();
        CountDownLatch release = new CountDownLatch(1);
        context.getBean("paymentTaskScheduler", TaskExecutor.class).execute(() -> {
            try {
                release.await();
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        });
        try {
            context.getBean(scheduler, TaskExecutor.class).execute(settlements::settleDue);
            awaitStatus(orderId, "SETTLED");
        } finally {
            release.countDown();
        }
        // 정각 정산은 한 번만 등록되어 있습니다.
        assertThat(context.getBean(ScheduledAnnotationBeanPostProcessor.class).getScheduledTasks())
                .filteredOn(task -> task.toString().contains("settleDue")).hasSize(1);
    }

    /** 환불과 정산이 다른 스레드에서 겹쳐도 둘 중 하나만 적용됩니다. */
    @Test
    void refundAndSettlementNeverBothApply() throws Exception {
        String recruit = recruit(FEE);
        for (int round = 0; round < 10; round++) {
            TOSS.reset();
            String traveler = token(newUser("동시"));
            String orderId = pay(traveler, join(recruit, traveler));
            makeDue(orderId);
            CompletableFuture<HttpResponse<String>> cancel = http.sendAsync(
                    request("DELETE", RECRUITS + "/" + recruit + "/applications/me", traveler, null),
                    HttpResponse.BodyHandlers.ofString());
            CompletableFuture.runAsync(settlements::settleDue).join();
            data(cancel.join());

            await(() -> !status(orderId).equals("REFUNDING"));
            assertThat(status(orderId)).isIn("REFUNDED", "SETTLED");
            assertThat(TOSS.cancels).hasValue(status(orderId).equals("REFUNDED") ? 1 : 0);
        }
    }

    /** 취소하고 다시 승인받는 사이 참가비가 바뀌면, 열어 둔 결제창으로 옛 금액을 낼 수 없습니다. */
    @Test
    void reapprovedApplicantCannotPayTheOldFee() throws Exception {
        String recruit = recruit(FEE);
        String traveler = token(newUser("여행자"));
        String application = join(recruit, traveler);
        String oldOrder = order(traveler, application).path("orderId").asString();
        data(send("DELETE", RECRUITS + "/" + recruit + "/applications/me", traveler, null));
        data(send("PUT", RECRUITS + "/" + recruit, guide, recruitBody("북촌 산책", 8000)));
        join(recruit, traveler);

        assertError(confirm(traveler, oldOrder, FEE), 409, "PAYMENT_NOT_ALLOWED");
        assertThat(TOSS.approvals).hasValue(0);
        assertThat(order(traveler, application).path("amount").asInt()).isEqualTo(8000);
    }

    /** 시작한 모임을 다시 미래로 옮기면 옛 일정으로 정산되고 같은 신청을 두 번 결제하게 됩니다. */
    @Test
    void startedMeetingCannotBeMovedAndSettledApplicationIsNotPaidAgain() throws Exception {
        String recruit = recruit(FEE);
        String traveler = token(newUser("여행자"));
        String application = join(recruit, traveler);
        String orderId = pay(traveler, application);
        startMeeting(recruit);
        data(send("DELETE", RECRUITS + "/" + recruit + "/applications/me", traveler, null));
        assertError(send("PUT", RECRUITS + "/" + recruit, guide, recruitBody("북촌 산책", FEE)), 409, "RECRUIT_NOT_OPEN");

        // 이미 미래로 옮긴 글이 남아 있어도, 정산까지 끝난 신청은 다시 결제하지 않습니다.
        makeDue(orderId);
        settlements.settleDue();
        jdbc.sql("UPDATE guide_recruits SET meeting_at = :at WHERE recruit_id = :id")
                .param("at", LocalDateTime.now().plusDays(5)).param("id", recruit).update();
        join(recruit, traveler);
        assertError(openOrder(traveler, application), 409, "ALREADY_PAID");
        assertThat(TOSS.approvals).hasValue(1);
    }

    /** 지운 글은 recruit_id가 비어도 모집 글별로 나눠 보여 줍니다. 환불 이유에는 누가 왜 지웠는지 적습니다. */
    @Test
    void recruitsDeletedByAnAdminStaySeparateInSettlementsAndExplainRefunds() throws Exception {
        long adminId = newUser("관리자");
        jdbc.sql("UPDATE users SET role = 'ADMIN' WHERE user_id = :id").param("id", adminId).update();
        String admin = token(adminId);
        LocalDateTime due = LocalDateTime.now().plusDays(1).truncatedTo(ChronoUnit.SECONDS);
        for (String title : List.of("북촌 산책", "서촌 산책")) {
            String recruit = recruit(title, FEE);
            String traveler = token(newUser("여행자"));
            String orderId = pay(traveler, join(recruit, traveler));
            startMeeting(recruit);
            jdbc.sql("UPDATE payments SET settle_due_at = :due WHERE order_id = :id").param("due", due)
                    .param("id", orderId).update();
            data(send("DELETE", "/api/v1/admin/contents/recruit/" + recruit, admin, null));
        }
        JsonNode settlements = data(send("GET", "/api/v1/users/me/settlements", guide, null));
        assertThat(settlements.size()).isEqualTo(2);
        assertThat(List.of(settlements.path(0).path("title").asString(), settlements.path(1).path("title").asString()))
                .containsExactlyInAnyOrder("북촌 산책", "서촌 산책");
        assertThat(settlements.path(0).path("paymentCount").asInt()).isEqualTo(1);

        String upcoming = recruit(FEE);
        String traveler = token(newUser("여행자"));
        String orderId = pay(traveler, join(upcoming, traveler));
        data(send("DELETE", "/api/v1/admin/contents/recruit/" + upcoming, admin, null));
        awaitStatus(orderId, "REFUNDED");
        assertThat(data(send("GET", "/api/v1/users/me/payments", traveler, null)).path(0).path("cancelReason")
                .asString()).isEqualTo("관리자의 모집 글 삭제");
    }

    @Test
    void guideIsSettledThreeDaysAfterTheMeetingWithoutTheFee() throws Exception {
        String recruit = recruit(5555);
        String first = token(newUser("여행자"));
        String second = token(newUser("동행자"));
        String canceled = token(newUser("취소자"));
        String firstOrder = pay(first, join(recruit, first), 5555);
        String secondOrder = pay(second, join(recruit, second), 5555);
        String refunded = pay(canceled, join(recruit, canceled), 5555);
        data(send("DELETE", RECRUITS + "/" + recruit + "/applications/me", canceled, null));
        awaitStatus(refunded, "REFUNDED");

        // 환불한 결제는 빼고, 수수료 10%는 결제마다 1원 미만을 버립니다.
        JsonNode scheduled = data(send("GET", "/api/v1/users/me/settlements", guide, null));
        assertThat(scheduled.size()).isEqualTo(1);
        assertSettlement(scheduled.path(0), recruit, "SCHEDULED", 2, 11110, 1110, 10000);
        assertThat(scheduled.path(0).path("title").asString()).isEqualTo("북촌 산책");
        assertThat(scheduled.path(0).path("settledAt").isNull()).isTrue();
        LocalDateTime meetingAt = LocalDateTime.parse(data(send("GET", RECRUITS + "/" + recruit, guide, null))
                .path("meetingAt").asString());
        assertThat(LocalDateTime.parse(scheduled.path(0).path("settleDueAt").asString()))
                .isEqualTo(meetingAt.plusDays(3));
        assertThat(data(send("GET", "/api/v1/users/me/settlements", first, null)).size()).isZero();
        assertError(send("GET", "/api/v1/users/me/settlements", null, null), 401, "UNAUTHORIZED");

        // 예정일 전에는 정산하지 않습니다.
        settlements.settleDue();
        assertThat(status(firstOrder)).isEqualTo("PAID");

        startMeeting(recruit);
        List.of(firstOrder, secondOrder, refunded).forEach(this::makeDue);
        settlements.settleDue();
        assertThat(List.of(status(firstOrder), status(secondOrder), status(refunded)))
                .containsExactly("SETTLED", "SETTLED", "REFUNDED");
        JsonNode completed = data(send("GET", "/api/v1/users/me/settlements", guide, null));
        assertThat(completed.size()).isEqualTo(1);
        assertSettlement(completed.path(0), recruit, "COMPLETED", 2, 11110, 1110, 10000);
        assertThat(completed.path(0).path("settledAt").isNull()).isFalse();

        // 정산한 뒤에 취소하거나 승인을 다시 보내도 환불하거나 다시 결제하지 않습니다.
        data(send("DELETE", RECRUITS + "/" + recruit + "/applications/me", first, null));
        assertThat(data(confirm(first, firstOrder, 5555)).path("status").asString()).isEqualTo("SETTLED");
        assertThat(TOSS.cancels).hasValue(1);
        assertThat(TOSS.approvals).hasValue(3);
    }

    /** 모임이 끝난 뒤 가이드가 탈퇴해도 결제와 정산 기록은 남고, 받는 사람과의 연결만 끊깁니다. */
    @Test
    void settlementRecordSurvivesTheGuide() throws Exception {
        String recruit = recruit(FEE);
        String traveler = token(newUser("여행자"));
        String orderId = pay(traveler, join(recruit, traveler));
        startMeeting(recruit);
        data(send("DELETE", "/api/v1/users/me", guide, null));
        assertThat(status(orderId)).isEqualTo("PAID");
        assertThat(count("SELECT COUNT(*) FROM payments WHERE guide_id IS NULL AND platform_fee = 500"
                + " AND order_id = '" + orderId + "'")).isEqualTo(1);

        makeDue(orderId);
        settlements.settleDue();
        assertThat(status(orderId)).isEqualTo("SETTLED");
        assertThat(TOSS.cancels).hasValue(0);
    }

    // ---- helpers ----

    private void makeDue(String orderId) {
        jdbc.sql("UPDATE payments SET settle_due_at = :due WHERE order_id = :id")
                .param("due", LocalDateTime.now().minusMinutes(1)).param("id", orderId).update();
    }

    private static void assertSettlement(JsonNode row, String recruit, String status, int count, long total, long fee,
                                         long amount) {
        assertThat(row.path("recruitId").asString()).isEqualTo(recruit);
        assertThat(row.path("status").asString()).isEqualTo(status);
        assertThat(row.path("paymentCount").asInt()).isEqualTo(count);
        assertThat(row.path("totalAmount").asLong()).isEqualTo(total);
        assertThat(row.path("platformFee").asLong()).isEqualTo(fee);
        assertThat(row.path("settlementAmount").asLong()).isEqualTo(amount);
    }

    /** updatedAt에 멈춘 결제를 바로 넣습니다. */
    private String stale(String status, LocalDateTime updatedAt) {
        String orderId = "it-" + UUID.randomUUID();
        orderIds.add(orderId);
        jdbc.sql("INSERT INTO payments (order_id, order_name, amount, status, payment_key, cancel_reason, updated_at)"
                        + " VALUES (:id, '북촌 산책', :amount, :status, :key, '참여 신청 취소', :updatedAt)")
                .param("id", orderId).param("amount", FEE).param("status", status).param("key", "key-" + orderId)
                .param("updatedAt", updatedAt).update();
        return orderId;
    }

    private void recover() {
        ReflectionTestUtils.invokeMethod(context.getBean("paymentRecoveryScheduler"), "recover");
    }

    private String recruit(int fee) throws Exception {
        return recruit("북촌 산책", fee);
    }

    private String recruit(String title, int fee) throws Exception {
        String id = data(send("POST", RECRUITS, guide, recruitBody(title, fee))).path("recruitId").asString();
        recruitIds.add(id);
        return id;
    }

    private static String recruitBody(String title, int fee) {
        return """
                {"regionCode":"11110","title":"%s","description":"함께 걸어요","meetingAt":"%s",
                 "meetingPlace":"경복궁역 3번 출구","maxParticipants":10,"feeAmount":%d}
                """.formatted(title, LocalDateTime.now().plusDays(3).truncatedTo(ChronoUnit.SECONDS), fee);
    }

    /** 새 회원이 결제했고 토스는 승인했지만 응답을 받지 못한 주문입니다. */
    private String loseResponse(String recruit) throws Exception {
        String traveler = token(newUser("끊김"));
        String orderId = order(traveler, join(recruit, traveler)).path("orderId").asString();
        TOSS.confirm = FakeToss.Confirm.APPROVE_BUT_LOSE_RESPONSE;
        assertError(confirm(traveler, orderId, FEE), 503, "PAYMENT_UNAVAILABLE");
        return orderId;
    }

    private String apply(String recruit, String token) throws Exception {
        return data(send("POST", RECRUITS + "/" + recruit + "/applications", token, null)).path("applicationId")
                .asString();
    }

    private void approve(String application) throws Exception {
        data(send("PATCH", "/api/v1/guide-applications/" + application + "/approve", guide, null));
    }

    private String join(String recruit, String token) throws Exception {
        String application = apply(recruit, token);
        approve(application);
        return application;
    }

    private void startMeeting(String recruit) {
        jdbc.sql("UPDATE guide_recruits SET meeting_at = '2026-01-01 10:00:00' WHERE recruit_id = :id")
                .param("id", recruit).update();
    }

    private void hide(String recruit, boolean hidden) {
        jdbc.sql("UPDATE guide_recruits SET is_hidden = :hidden WHERE recruit_id = :id").param("hidden", hidden)
                .param("id", recruit).update();
    }

    private HttpResponse<String> openOrder(String token, String application) throws Exception {
        return send("POST", PAYMENTS, token, "{\"applicationId\":\"" + application + "\"}");
    }

    private JsonNode order(String token, String application) throws Exception {
        JsonNode order = data(openOrder(token, application));
        orderIds.add(order.path("orderId").asString());
        return order;
    }

    private String pay(String token, String application) throws Exception {
        return pay(token, application, FEE);
    }

    private String pay(String token, String application, int amount) throws Exception {
        String orderId = order(token, application).path("orderId").asString();
        assertThat(data(confirm(token, orderId, amount)).path("status").asString()).isEqualTo("PAID");
        return orderId;
    }

    private HttpResponse<String> confirm(String token, String orderId, int amount) throws Exception {
        return send("POST", PAYMENTS + "/confirm", token, confirmBody(orderId, amount));
    }

    private static String confirmBody(String orderId, int amount) {
        return "{\"paymentKey\":\"key-%s\",\"orderId\":\"%s\",\"amount\":%d}".formatted(orderId, orderId, amount);
    }

    private String status(String orderId) {
        return jdbc.sql("SELECT status FROM payments WHERE order_id = :id").param("id", orderId).query(String.class)
                .single();
    }

    private void awaitStatus(String orderId, String expected) throws InterruptedException {
        await(() -> status(orderId).equals(expected));
        assertThat(status(orderId)).isEqualTo(expected);
    }

    private static void await(java.util.function.BooleanSupplier done) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        while (!done.getAsBoolean() && System.nanoTime() < deadline) {
            Thread.sleep(50);
        }
    }

    private long newUser(String nickname) {
        LocalDateTime now = LocalDateTime.now();
        long id = users.signUp("google", UUID.randomUUID().toString(), nickname, now, now).getUserId();
        userIds.add(id);
        return id;
    }

    private String token(long userId) {
        return sessions.open(userId).getAccessToken();
    }

    private long count(String sql) {
        return jdbc.sql(sql).query(Long.class).single();
    }

    private HttpResponse<String> send(String method, String path, String token, String body) throws Exception {
        return http.send(request(method, path, token, body), HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest request(String method, String path, String token, String body) {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).method(method,
                body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        if (body != null) {
            request.header("Content-Type", "application/json");
        }
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return request.build();
    }

    private JsonNode data(HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return json.readTree(response.body()).path("data");
    }

    private void assertError(HttpResponse<String> response, int status, String code) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        assertThat(json.readTree(response.body()).path("code").asString()).isEqualTo(code);
    }
}
