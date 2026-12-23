package com.masil.verification.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.masil.verification.dto.ReverseGeocodeResult;
import com.sun.net.httpserver.HttpServer;

/** 실제 TMAP 대신 같은 모양으로 답하는 가짜 서버에 요청을 보냅니다. */
@ExtendWith(OutputCaptureExtension.class)
class TmapReverseGeocodingClientTest {
    private static final BigDecimal LAT = new BigDecimal("37.5636");
    private static final BigDecimal LNG = new BigDecimal("126.9826");
    private HttpServer server;
    private TmapReverseGeocodingClient client;
    private int status = 200;
    private String response = "";
    private String requestedUri;
    private String requestedKey;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            requestedUri = exchange.getRequestURI().toString();
            requestedKey = exchange.getRequestHeaders().getFirst("appKey");
            byte[] body = response.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json;charset=utf-8");
            exchange.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
            if (body.length > 0) {
                exchange.getResponseBody().write(body);
            }
            exchange.close();
        });
        server.start();
        client = new TmapReverseGeocodingClient("test-key", baseUrl());
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void readsLegalDongAndNames() {
        response = """
                {"addressInfo":{"fullAddress":"서울특별시 중구 명동,서울특별시 중구 명동1가,서울특별시 중구 명동길 14",
                  "addressType":"A10","city_do":"서울특별시","gu_gun":"중구","eup_myun":"","adminDong":"명동",
                  "adminDongCode":"1114055000","legalDong":"명동1가","legalDongCode":"1114010100","ri":"",
                  "bunji":"54-1"}}
                """;

        ReverseGeocodeResult result = client.reverseGeocode(LAT, LNG);

        assertThat(result.getSidoName()).isEqualTo("서울특별시");
        assertThat(result.getSigunguName()).isEqualTo("중구");
        assertThat(result.getLegalDongCode()).isEqualTo("1114010100");
        assertThat(result.getAddress()).isEqualTo("서울특별시 중구 명동");
        assertThat(requestedKey).isEqualTo("test-key");
        assertThat(requestedUri).startsWith("/tmap/geo/reversegeocoding?").contains("version=1")
                .contains("lat=37.5636").contains("lon=126.9826").contains("coordType=WGS84GEO")
                .contains("addressType=A10");
    }

    @Test
    void readsRealTmapSamples() {
        // 실제 TMAP 응답(addressType A10)의 addressInfo 값입니다. 서울시청, 수원 장안구청, 광주청사, 세종시청 순서입니다.
        assertSample("서울특별시", "중구", "1114010300",
                "서울특별시 중구 명동,서울특별시 중구 태평로1가 31,서울특별시 중구 세종대로 110 서울특별시청",
                "서울특별시 중구 명동");
        assertSample("경기도", "수원시 장안구", "4111113600",
                "경기도 수원시 장안구 조원2동,경기도 수원시 장안구 조원동 888,경기도 수원시 장안구 송원로 101 장안구청",
                "경기도 수원시 장안구 조원2동");
        assertSample("전남광주통합특별시", "서구", "1224012000",
                "전남광주통합특별시 서구 치평동,전남광주통합특별시 서구 치평동 1200,전남광주통합특별시 서구 내방로 111 전남광주통합특별시 광주청사",
                "전남광주통합특별시 서구 치평동");
        assertSample("세종특별자치시", "", "3611010300",
                "세종특별자치시 보람동,세종특별자치시 보람동 718,세종특별자치시 한누리대로 2130 세종특별자치시청",
                "세종특별자치시 보람동");
    }

    private void assertSample(String cityDo, String guGun, String legalDongCode, String fullAddress,
                              String firstAddress) {
        response = "{\"addressInfo\":{\"fullAddress\":\"" + fullAddress + "\",\"addressType\":\"A10\",\"city_do\":\""
                + cityDo + "\",\"gu_gun\":\"" + guGun + "\",\"legalDongCode\":\"" + legalDongCode + "\"}}";

        ReverseGeocodeResult result = client.reverseGeocode(LAT, LNG);

        assertThat(result.getSidoName()).isEqualTo(cityDo);
        assertThat(result.getSigunguName()).isEqualTo(guGun);
        assertThat(result.getLegalDongCode()).isEqualTo(legalDongCode);
        assertThat(result.getAddress()).isEqualTo(firstAddress);
    }

    @Test
    void missingFieldsBecomeEmptyStrings() {
        response = """
                {"addressInfo":{"fullAddress":"세종특별자치시 한솔동","city_do":"세종특별자치시"}}
                """;

        ReverseGeocodeResult result = client.reverseGeocode(LAT, LNG);

        assertThat(result.getSigunguName()).isEmpty();
        assertThat(result.getLegalDongCode()).isEmpty();
        assertThat(result.getAddress()).isEqualTo("세종특별자치시 한솔동");
    }

    @Test
    void failuresAreTmapUnavailable() {
        status = 400;
        response = "{\"error\":{\"id\":\"400\",\"category\":\"tmap\",\"code\":\"1100\",\"message\":\"bad\"}}";
        assertUnavailable(() -> client.reverseGeocode(LAT, LNG));

        status = 200;
        response = "{\"something\":{}}";
        assertUnavailable(() -> client.reverseGeocode(LAT, LNG));

        response = "{\"addressInfo\":{}}";
        assertUnavailable(() -> client.reverseGeocode(LAT, LNG));

        response = "not json";
        assertUnavailable(() -> client.reverseGeocode(LAT, LNG));

        status = 204;
        response = "";
        assertUnavailable(() -> client.reverseGeocode(LAT, LNG));
    }

    @Test
    void blankKeyDoesNotCallTmap() {
        TmapReverseGeocodingClient noKey = new TmapReverseGeocodingClient(" ", baseUrl());

        assertUnavailable(() -> noKey.reverseGeocode(LAT, LNG));
        assertThat(requestedUri).isNull();
    }

    /** 헤더에 넣을 수 없는 키는 예외 메시지에 그대로 담기므로, 쓰지 않고 키 이름만 남깁니다. */
    @Test
    void keysThatCannotBeSentAreTreatedAsMissing(CapturedOutput output) {
        TmapReverseGeocodingClient badKey = new TmapReverseGeocodingClient("secret-한글", baseUrl());

        assertUnavailable(() -> badKey.reverseGeocode(LAT, LNG));
        assertThat(requestedUri).isNull();
        assertThat(output).contains("TMAP_APP_KEY").doesNotContain("secret-한글");
        response = "{\"addressInfo\":{\"city_do\":\"서울특별시\"}}";
        new TmapReverseGeocodingClient(" test-key\n", baseUrl()).reverseGeocode(LAT, LNG);
        assertThat(requestedKey).isEqualTo("test-key");
    }

    private String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/tmap";
    }

    private static void assertUnavailable(ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode()).isEqualTo(ErrorCode.TMAP_UNAVAILABLE);
    }
}
