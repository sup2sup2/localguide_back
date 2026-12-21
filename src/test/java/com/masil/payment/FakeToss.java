package com.masil.payment;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 토스페이먼츠 대신 승인·조회·취소에 답하는 가짜 서버입니다. 결제 상태를 기억해 실제처럼 두 번째 승인·취소를 거절합니다. */
class FakeToss {
    enum Confirm { APPROVE, REJECT, APPROVE_BUT_LOSE_RESPONSE, LOSE_REQUEST }

    private final HttpServer server;
    private final JsonMapper json = JsonMapper.builder().build();
    /** 주문번호 → {paymentKey, status, amount} */
    private final Map<String, String[]> payments = new ConcurrentHashMap<>();
    final AtomicInteger approvals = new AtomicInteger();
    final AtomicInteger cancels = new AtomicInteger();
    volatile Confirm confirm = Confirm.APPROVE;
    volatile int cancelFailures;
    /** 승인 요청을 받고 답하기 전에 실행합니다. */
    volatile Runnable beforeApproval = () -> { };

    FakeToss() {
        try {
            server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
        server.setExecutor(Executors.newCachedThreadPool(task -> {
            Thread thread = new Thread(task, "fake-toss");
            thread.setDaemon(true);
            return thread;
        }));
        server.createContext("/v1/payments/confirm", this::confirm);
        server.createContext("/v1/payments/orders/", this::find);
        server.createContext("/v1/payments/", this::cancel);
        server.start();
    }

    String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    void reset() {
        confirm = Confirm.APPROVE;
        cancelFailures = 0;
        beforeApproval = () -> { };
        approvals.set(0);
        cancels.set(0);
    }

    String status(String orderId) {
        String[] payment = payments.get(orderId);
        return payment == null ? null : payment[1];
    }

    private void confirm(HttpExchange exchange) throws IOException {
        JsonNode body = json.readTree(exchange.getRequestBody().readAllBytes());
        String orderId = body.path("orderId").asString();
        beforeApproval.run();
        if (confirm == Confirm.LOSE_REQUEST) {
            error(exchange, 500, "FAILED_INTERNAL_SYSTEM_PROCESSING");
            return;
        }
        if (confirm == Confirm.REJECT) {
            error(exchange, 403, "REJECT_CARD_COMPANY");
            return;
        }
        String[] created = {body.path("paymentKey").asString(), "DONE", body.path("amount").asString()};
        if (payments.putIfAbsent(orderId, created) != null) {
            error(exchange, 400, "ALREADY_PROCESSED_PAYMENT");
            return;
        }
        approvals.incrementAndGet();
        if (confirm == Confirm.APPROVE_BUT_LOSE_RESPONSE) {
            error(exchange, 500, "FAILED_INTERNAL_SYSTEM_PROCESSING");
            return;
        }
        reply(exchange, 200, payment(orderId));
    }

    private void find(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        String orderId = path.substring(path.lastIndexOf('/') + 1);
        if (payments.containsKey(orderId)) {
            reply(exchange, 200, payment(orderId));
        } else {
            error(exchange, 404, "NOT_FOUND_PAYMENT");
        }
    }

    private synchronized void cancel(HttpExchange exchange) throws IOException {
        String paymentKey = exchange.getRequestURI().getPath().split("/")[3];
        exchange.getRequestBody().readAllBytes();
        if (cancelFailures > 0) {
            cancelFailures--;
            error(exchange, 500, "FAILED_INTERNAL_SYSTEM_PROCESSING");
            return;
        }
        for (var entry : payments.entrySet()) {
            if (entry.getValue()[0].equals(paymentKey)) {
                if (entry.getValue()[1].equals("CANCELED")) {
                    error(exchange, 400, "ALREADY_CANCELED_PAYMENT");
                    return;
                }
                entry.getValue()[1] = "CANCELED";
                cancels.incrementAndGet();
                reply(exchange, 200, payment(entry.getKey()));
                return;
            }
        }
        error(exchange, 404, "NOT_FOUND_PAYMENT");
    }

    private String payment(String orderId) {
        String[] payment = payments.get(orderId);
        String cancels = payment[1].equals("CANCELED")
                ? "[{\"cancelAmount\":%s,\"canceledAt\":\"2026-12-22T01:00:00+09:00\"}]".formatted(payment[2]) : "null";
        return """
                {"paymentKey":"%s","orderId":"%s","status":"%s","totalAmount":%s,"method":"카드",
                 "approvedAt":"2026-12-21T03:04:05Z","receipt":{"url":"https://example.test/receipt"},"cancels":%s}
                """.formatted(payment[0], orderId, payment[1], payment[2], cancels);
    }

    private static void error(HttpExchange exchange, int status, String code) throws IOException {
        reply(exchange, status, "{\"code\":\"" + code + "\",\"message\":\"실패\"}");
    }

    private static void reply(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json;charset=utf-8");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
