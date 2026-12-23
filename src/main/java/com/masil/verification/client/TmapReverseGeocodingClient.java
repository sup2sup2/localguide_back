package com.masil.verification.client;

import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import com.masil.course.client.ApiKey;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.masil.verification.dto.ReverseGeocodeResult;

import lombok.extern.slf4j.Slf4j;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;

/**
 * TMAP ReverseGeocoding으로 좌표를 법정동 시/군/구로 바꿉니다(F301).
 * 키 없음·HTTP 오류·시간 초과(5초)·알 수 없는 응답은 TMAP_UNAVAILABLE(503)입니다.
 * 좌표는 요청에만 쓰고 로그·예외 메시지에 남기지 않습니다. 예외 메시지에는 좌표가 든 URL이 들어갈 수 있어
 * 예외 종류만 로그에 남깁니다.
 */
@Slf4j
@Component
public class TmapReverseGeocodingClient {
    private final RestClient client;
    private final boolean configured;

    public TmapReverseGeocodingClient(@Value("${masil.tmap.app-key:}") String appKey,
                                      @Value("${masil.tmap.base-url:https://apis.openapi.sk.com/tmap}") String baseUrl) {
        String key = ApiKey.usable("TMAP_APP_KEY", appKey);
        configured = !key.isEmpty();
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofSeconds(5));
        client = RestClient.builder().requestFactory(factory).baseUrl(baseUrl).defaultHeader("appKey", key).build();
    }

    public ReverseGeocodeResult reverseGeocode(BigDecimal lat, BigDecimal lng) {
        if (!configured) {
            log.warn("TMAP reversegeocoding skipped: TMAP_APP_KEY is not set or not usable");
            throw new BusinessException(ErrorCode.TMAP_UNAVAILABLE);
        }
        try {
            // A10: 행정동·법정동·도로명 주소를 함께 받습니다. 법정동 코드(legalDongCode)가 들어 있습니다.
            JsonNode result = client.get().uri(uri -> uri.path("/geo/reversegeocoding").queryParam("version", 1)
                            .queryParam("lat", lat.toPlainString()).queryParam("lon", lng.toPlainString())
                            .queryParam("coordType", "WGS84GEO").queryParam("addressType", "A10").build())
                    .accept(MediaType.APPLICATION_JSON).retrieve().body(JsonNode.class);
            return parse(result);
        } catch (RestClientResponseException ex) {
            log.warn("TMAP reversegeocoding failed: HTTP {}", ex.getStatusCode().value());
            throw new BusinessException(ErrorCode.TMAP_UNAVAILABLE);
        } catch (RestClientException | JacksonException | IllegalStateException ex) {
            log.warn("TMAP reversegeocoding failed: {}", ex instanceof IllegalStateException ? ex.getMessage()
                    : ex.getClass().getSimpleName());
            throw new BusinessException(ErrorCode.TMAP_UNAVAILABLE);
        }
    }

    /**
     * 응답의 addressInfo에서 city_do, gu_gun, legalDongCode, fullAddress를 읽습니다.
     * addressInfo가 없거나 시/도·법정동 코드가 모두 비어 있으면 알 수 없는 응답으로 봅니다.
     */
    static ReverseGeocodeResult parse(JsonNode result) {
        JsonNode info = result == null ? null : result.path("addressInfo");
        if (info == null || !info.isObject()) {
            throw new IllegalStateException("unexpected reversegeocoding response");
        }
        String sido = text(info, "city_do");
        String sigungu = text(info, "gu_gun");
        String legalDongCode = text(info, "legalDongCode");
        String fullAddress = text(info, "fullAddress");
        // A10은 "행정동 주소,법정동 주소,도로명 주소"처럼 쉼표로 이어 옵니다. 첫 주소만 씁니다.
        int comma = fullAddress.indexOf(',');
        String address = (comma < 0 ? fullAddress : fullAddress.substring(0, comma)).strip();
        if (sido.isEmpty() && legalDongCode.isEmpty() && address.isEmpty()) {
            throw new IllegalStateException("unexpected reversegeocoding response");
        }
        return new ReverseGeocodeResult(sido, sigungu, legalDongCode, address);
    }

    private static String text(JsonNode node, String field) {
        return node.path(field).asString("").strip();
    }
}
