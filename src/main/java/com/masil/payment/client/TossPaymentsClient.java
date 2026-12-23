package com.masil.payment.client;

import java.net.http.HttpClient;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;

import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;

/**
 * 토스페이먼츠 결제 승인·조회·취소 API를 부릅니다.
 * 토스가 거절하면(4xx) {@link TossRejectedException}, 결과를 알 수 없으면(키 없음·키 오류·시간 초과·5xx·알 수 없는 응답)
 * PAYMENT_UNAVAILABLE을 던집니다. 둘을 섞으면 이미 나간 돈을 실패로 적을 수 있어 나눕니다.
 * 로그에는 키, paymentKey, 응답 본문을 남기지 않습니다.
 */
@Slf4j
@Component
public class TossPaymentsClient {
    private static final ZoneId KOREA = ZoneId.of("Asia/Seoul");
    private static final int MAX_REASON_LENGTH = 200;

    private final RestClient client;
    /** 결제창을 여는 데 쓰는 공개 키입니다. */
    @Getter
    private final String clientKey;
    @Getter
    private final boolean configured;

    public TossPaymentsClient(@Value("${masil.toss.client-key:}") String clientKey,
                              @Value("${masil.toss.secret-key:}") String secretKey,
                              @Value("${masil.toss.base-url:https://api.tosspayments.com}") String baseUrl) {
        this.clientKey = clientKey;
        // 이 프로젝트는 테스트 결제만 합니다. 실제 돈이 나가는 live 키는 넣어도 쓰지 않습니다.
        configured = clientKey.startsWith("test_") && secretKey.startsWith("test_");
        if (!configured && !(clientKey.isBlank() && secretKey.isBlank())) {
            log.error("Toss payments disabled: TOSS_CLIENT_KEY and TOSS_SECRET_KEY must both be test keys (test_...)");
        }
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        // 승인은 카드사 응답까지 기다리므로 넉넉히 둡니다.
        factory.setReadTimeout(Duration.ofSeconds(30));
        client = RestClient.builder().requestFactory(factory).baseUrl(baseUrl)
                .defaultHeaders(headers -> headers.setBasicAuth(secretKey, "")).build();
    }

    /** 결제창에서 인증을 마친 결제를 승인합니다. 이때 돈이 나갑니다. 인증 후 10분 안에 불러야 합니다. */
    public TossPayment confirm(String paymentKey, String orderId, int amount) {
        return call("confirm", () -> parse(client.post().uri("/v1/payments/confirm")
                .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                .body(Map.of("paymentKey", paymentKey, "orderId", orderId, "amount", amount))
                .retrieve().body(JsonNode.class)));
    }

    /**
     * 우리 주문번호로 결제를 찾습니다. 토스에 그런 결제가 없으면 비어 있습니다.
     * paymentKey는 브라우저가 보낸 값이라 다른 주문의 것일 수 있으므로 조회에는 쓰지 않습니다.
     */
    public Optional<TossPayment> findByOrderId(String orderId) {
        return call("find", () -> {
            try {
                return Optional.of(parse(client.get().uri("/v1/payments/orders/{orderId}", orderId)
                        .accept(MediaType.APPLICATION_JSON).retrieve().body(JsonNode.class)));
            } catch (RestClientResponseException ex) {
                if (ex.getStatusCode().value() == 404) {
                    return Optional.empty();
                }
                throw ex;
            }
        });
    }

    /**
     * 전액 취소합니다. 두 번 불러도 두 번째는 ALREADY_CANCELED_PAYMENT로 거절되어 돈이 두 번 나가지 않으므로 멱등키는 쓰지 않습니다.
     * 멱등키를 쓰면 처음 받은 오류가 15일 동안 되풀이되어 다시 시도할 수 없습니다.
     */
    public TossPayment cancel(String paymentKey, String reason) {
        String cancelReason = reason.length() > MAX_REASON_LENGTH ? reason.substring(0, MAX_REASON_LENGTH) : reason;
        return call("cancel", () -> parse(client.post().uri("/v1/payments/{paymentKey}/cancel", paymentKey)
                .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                .body(Map.of("cancelReason", cancelReason)).retrieve().body(JsonNode.class)));
    }

    private <T> T call(String api, Supplier<T> request) {
        if (!configured) {
            log.warn("Toss {} skipped: test keys are not set", api);
            throw new BusinessException(ErrorCode.PAYMENT_UNAVAILABLE);
        }
        try {
            return request.get();
        } catch (RestClientResponseException ex) {
            HttpStatusCode status = ex.getStatusCode();
            String code = errorCode(ex);
            log.warn("Toss {} failed: HTTP {} {}", api, status.value(), code);
            // 401(키 오류)과 429(호출 한도)는 결제가 거절된 것이 아닙니다.
            if (status.is4xxClientError() && status.value() != 401 && status.value() != 429) {
                throw new TossRejectedException(status.value(), code);
            }
            throw new TossUnavailableException(status.value(), code);
        } catch (RestClientException | JacksonException | IllegalStateException ex) {
            log.warn("Toss {} failed: {}", api, ex instanceof IllegalStateException ? ex.getMessage()
                    : ex.getClass().getSimpleName());
            throw new BusinessException(ErrorCode.PAYMENT_UNAVAILABLE);
        }
    }

    private static String errorCode(RestClientResponseException ex) {
        try {
            JsonNode body = ex.getResponseBodyAs(JsonNode.class);
            String code = body == null ? "" : body.path("code").asString("");
            // 로그에 그대로 남기므로 토스 코드 모양(대문자·숫자·밑줄)만 받습니다.
            return code.matches("[A-Z0-9_]{1,100}") ? code : "UNKNOWN";
        } catch (RestClientException | JacksonException | IllegalStateException ignored) {
            return "UNKNOWN";
        }
    }

    private static TossPayment parse(JsonNode node) {
        if (node == null || !node.path("paymentKey").isString() || !node.path("status").isString()
                || !node.path("totalAmount").isNumber()) {
            throw new IllegalStateException("unexpected payment response");
        }
        JsonNode cancels = node.path("cancels");
        JsonNode lastCancel = cancels.isEmpty() ? cancels : cancels.path(cancels.size() - 1);
        return TossPayment.builder()
                .paymentKey(node.path("paymentKey").asString())
                .status(node.path("status").asString())
                .totalAmount(node.path("totalAmount").asInt())
                .method(node.path("method").isString() ? node.path("method").asString() : null)
                .receiptUrl(receiptUrl(node.path("receipt").path("url")))
                .approvedAt(time(node.path("approvedAt")))
                .canceledAt(time(lastCancel.path("canceledAt")))
                .build();
    }

    /** 화면에 링크로 나가므로 https 주소만 받습니다. */
    private static String receiptUrl(JsonNode url) {
        String value = url.isString() ? url.asString() : "";
        return value.startsWith("https://") && value.length() <= 500 ? value : null;
    }

    private static LocalDateTime time(JsonNode value) {
        if (!value.isString()) {
            return null;
        }
        try {
            return OffsetDateTime.parse(value.asString()).atZoneSameInstant(KOREA).toLocalDateTime();
        } catch (DateTimeParseException ex) {
            throw new IllegalStateException("unexpected payment response");
        }
    }
}
