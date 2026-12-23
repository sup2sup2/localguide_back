package com.masil.payment.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Base64;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.sun.net.httpserver.HttpServer;

/** 실제 토스 대신 같은 모양으로 답하는 가짜 서버에 요청을 보냅니다. */
class TossPaymentsClientTest {
    private static final String DONE = """
            {"paymentKey":"pay-1","orderId":"masil-1","status":"DONE","totalAmount":5000,"method":"카드",
             "approvedAt":"2026-12-21T20:30:00+09:00","receipt":{"url":"javascript:alert(1)"},"cancels":null}
            """;
    private HttpServer server;
    private TossPaymentsClient client;
    private int status = 200;
    private String response = DONE;
    private String requestLine;
    private String authorization;
    private String requestBody;
    private int requests;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            requests++;
            requestLine = exchange.getRequestMethod() + " " + exchange.getRequestURI();
            authorization = exchange.getRequestHeaders().getFirst("Authorization");
            requestBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            byte[] body = response.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json;charset=utf-8");
            exchange.sendResponseHeaders(status, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        client = client("test_ck_1", "test_sk_1");
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void confirmSendsTheSecretKeyAndReadsTheResult() {
        TossPayment payment = client.confirm("pay-1", "masil-1", 5000);

        assertThat(requestLine).isEqualTo("POST /v1/payments/confirm");
        // 시크릿 키 뒤에 콜론을 붙여 인코딩해야 합니다.
        assertThat(authorization).isEqualTo("Basic " + Base64.getEncoder().encodeToString("test_sk_1:".getBytes()));
        assertThat(requestBody).contains("\"paymentKey\":\"pay-1\"", "\"orderId\":\"masil-1\"", "\"amount\":5000");
        assertThat(payment.isDone()).isTrue();
        assertThat(payment.getTotalAmount()).isEqualTo(5000);
        assertThat(payment.getApprovedAt()).isEqualTo(LocalDateTime.of(2026, 12, 21, 20, 30));
        assertThat(payment.getCanceledAt()).isNull();
        // 화면에 링크로 나가는 주소는 https만 받습니다.
        assertThat(payment.getReceiptUrl()).isNull();
    }

    @Test
    void cancelReadsTheLastCancelTime() {
        response = """
                {"paymentKey":"pay-1","status":"CANCELED","totalAmount":5000,"approvedAt":"2026-12-21T20:30:00+09:00",
                 "cancels":[{"canceledAt":"2026-12-21T15:00:00Z"}]}
                """;
        TossPayment payment = client.cancel("pay-1", "취소".repeat(150));

        assertThat(requestLine).isEqualTo("POST /v1/payments/pay-1/cancel");
        assertThat(requestBody).contains("\"cancelReason\":\"" + "취소".repeat(100) + "\"");
        assertThat(payment.isCanceled()).isTrue();
        assertThat(payment.getCanceledAt()).isEqualTo(LocalDateTime.of(2026, 12, 22, 0, 0));
    }

    /** 거절(돈이 나가지 않음)과 결과를 모르는 오류를 섞으면 안 됩니다. */
    @Test
    void rejectionAndUnknownResultAreDifferentErrors() {
        status = 403;
        response = "{\"code\":\"REJECT_CARD_COMPANY\",\"message\":\"거절\"}";
        assertRejected(() -> client.confirm("pay-1", "masil-1", 5000), "REJECT_CARD_COMPANY");
        response = "<html>";
        assertRejected(() -> client.confirm("pay-1", "masil-1", 5000), "UNKNOWN");

        for (int unknown : new int[] {401, 429, 500, 503}) {
            status = unknown;
            response = "{\"code\":\"SOMETHING\"}";
            assertUnavailable(() -> client.confirm("pay-1", "masil-1", 5000));
            assertThatThrownBy(() -> client.cancel("pay-1", "취소")).isInstanceOfSatisfying(
                    TossUnavailableException.class, ex -> {
                        assertThat(ex.getHttpStatus()).isEqualTo(unknown);
                        assertThat(ex.getCode()).isEqualTo("SOMETHING");
                    });
        }
        status = 200;
        response = "{\"status\":\"DONE\"}";
        assertUnavailable(() -> client.confirm("pay-1", "masil-1", 5000));
        server.stop(0);
        assertUnavailable(() -> client.confirm("pay-1", "masil-1", 5000));
    }

    @Test
    void missingOrderIsEmptyButOtherLookupErrorsAreNot() {
        assertThat(client.findByOrderId("masil-1")).isPresent();
        assertThat(requestLine).isEqualTo("GET /v1/payments/orders/masil-1");
        status = 404;
        response = "{\"code\":\"NOT_FOUND_PAYMENT\"}";
        assertThat(client.findByOrderId("masil-1")).isEmpty();
        status = 401;
        assertUnavailable(() -> client.findByOrderId("masil-1"));
    }

    @Test
    void liveOrMissingKeysNeverReachToss() {
        assertThat(client.isConfigured()).isTrue();
        for (TossPaymentsClient refused : new TossPaymentsClient[] {client("live_ck_1", "live_sk_1"),
                client("test_ck_1", "live_sk_1"), client("test_ck_1", ""), client("", "")}) {
            assertThat(refused.isConfigured()).isFalse();
            assertUnavailable(() -> refused.confirm("pay-1", "masil-1", 5000));
        }
        assertThat(requests).isZero();
    }

    private TossPaymentsClient client(String clientKey, String secretKey) {
        return new TossPaymentsClient(clientKey, secretKey, "http://127.0.0.1:" + server.getAddress().getPort());
    }

    private static void assertRejected(ThrowingCallable call, String code) {
        assertThatThrownBy(call).isInstanceOfSatisfying(TossRejectedException.class,
                ex -> assertThat(ex.getCode()).isEqualTo(code));
    }

    private static void assertUnavailable(ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOfSatisfying(BusinessException.class,
                ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.PAYMENT_UNAVAILABLE));
    }
}
