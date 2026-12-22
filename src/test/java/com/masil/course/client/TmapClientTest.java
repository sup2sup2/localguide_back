package com.masil.course.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import com.masil.course.dto.CourseOptimizeResponse;
import com.masil.course.dto.CourseRouteResponse;
import com.masil.course.dto.RoutePoint;
import com.masil.course.dto.TmapPlacePageResponse;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 실제 TMAP 대신 같은 모양으로 답하는 가짜 서버에 요청을 보냅니다. */
@ExtendWith(OutputCaptureExtension.class)
class TmapClientTest {
    private static final LocalDateTime NINE = LocalDateTime.of(2026, 12, 20, 9, 0);
    private static final RoutePoint START = point("35.1151", "129.0415");
    private static final RoutePoint END = point("35.1587", "129.1604");
    private static final RoutePoint VIA_0 = point("35.1532", "129.1187");
    private static final RoutePoint VIA_1 = point("35.0517", "129.0847");
    private HttpServer server;
    private TmapClient client;
    private int status = 200;
    private String response = "";
    private String requestedUri;
    private String requestedKey;
    private String requestBody;
    private final List<String> requestBodies = new ArrayList<>();
    private UnaryOperator<String> responder = body -> response;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            requestedUri = exchange.getRequestURI().toString();
            requestedKey = exchange.getRequestHeaders().getFirst("appKey");
            requestBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            requestBodies.add(requestBody);
            byte[] body = responder.apply(requestBody).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json;charset=utf-8");
            exchange.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
            if (body.length > 0) {
                exchange.getResponseBody().write(body);
            }
            exchange.close();
        });
        server.start();
        client = new TmapClient("test-key", "http://127.0.0.1:" + server.getAddress().getPort() + "/tmap");
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    // ---- 장소 검색 ----

    @Test
    void placesUseEntranceCoordinatesAndRoadAddress() {
        response = """
                {"searchPoiInfo":{"totalCount":"41","count":"20","page":"2","pois":{"poi":[
                  {"id":"152115","name":"태종대","frontLat":"35.06200039","frontLon":"129.08251454",
                   "noorLat":"35.05308481","noorLon":"129.08720882",
                   "newAddressList":{"newAddress":[{"fullAddressRoad":"부산 영도구 전망로 24"}]}},
                  {"id":"2","name":"도로명 없는 곳","frontLat":"0","frontLon":"","noorLat":"35.1","noorLon":"129.1",
                   "upperAddrName":"부산","middleAddrName":"영도구","lowerAddrName":"동삼동","detailAddrName":"",
                   "firstNo":"19","secondNo":"2","newAddressList":{"newAddress":[]}},
                  {"id":"3","name":"좌표 없는 곳","frontLat":"","frontLon":"","noorLat":"","noorLon":""}]}}}
                """;
        TmapPlacePageResponse page = client.searchPlaces("태종대 & 카페", 2);

        assertThat(requestedKey).isEqualTo("test-key");
        assertThat(requestedUri).startsWith("/tmap/pois?").contains("page=2", "count=20", "multiPoint=Y",
                "searchKeyword=%ED%83%9C%EC%A2%85%EB%8C%80%20%26%20%EC%B9%B4%ED%8E%98");
        assertThat(page.getTotalElements()).isEqualTo(41);
        assertThat(page.getTotalPages()).isEqualTo(3);
        assertThat(page.getContent()).hasSize(2);
        assertThat(page.getContent().get(0).getSourceType()).isEqualTo("TMAP");
        assertThat(page.getContent().get(0).getExternalPlaceId()).isEqualTo("152115");
        assertThat(page.getContent().get(0).getLat()).isEqualByComparingTo("35.06200039");
        assertThat(page.getContent().get(0).getAddress()).isEqualTo("부산 영도구 전망로 24");
        assertThat(page.getContent().get(1).getLat()).isEqualByComparingTo("35.1");
        assertThat(page.getContent().get(1).getAddress()).isEqualTo("부산 영도구 동삼동 19-2");
    }

    @Test
    void noPlacesIsAnEmptyPage() {
        status = 204;
        TmapPlacePageResponse page = client.searchPlaces("없는 장소", 1);
        assertThat(page.getContent()).isEmpty();
        assertThat(page.getTotalElements()).isZero();
    }

    // ---- 순서 추천·경로 ----

    @Test
    void optimizeReturnsRecommendedOrderWithItsRoute() throws Exception {
        response = stopsResponse("2", "1");
        CourseOptimizeResponse result = client.optimize(NINE, START, END, List.of(VIA_0, VIA_1));

        assertThat(requestedUri).isEqualTo("/tmap/routes/routeOptimization10?version=1");
        JsonNode sent = JsonMapper.builder().build().readTree(requestBody);
        assertThat(sent.path("startTime").asString()).isEqualTo("202612200900");
        assertThat(sent.path("startX").asString()).isEqualTo("129.0415");
        assertThat(sent.path("startY").asString()).isEqualTo("35.1151");
        // "0"은 TMAP이 빈 값으로 보고 거절하므로 1부터 보냅니다.
        assertThat(sent.path("viaPoints").path(0).path("viaPointId").asString()).isEqualTo("1");
        assertThat(sent.path("viaPoints").path(1).path("viaPointId").asString()).isEqualTo("2");
        assertThat(sent.path("viaPoints").path(1).path("viaY").asString()).isEqualTo("35.0517");

        assertThat(result.getStopOrder()).containsExactly(1, 0);
        CourseRouteResponse route = result.getRoute();
        assertThat(route.getTotalDistanceM()).isEqualTo(5626);
        assertThat(route.getTotalDurationSec()).isEqualTo(1213);
        // 두 번째 경유지는 첫 번째와 같은 자리라 선이 없지만 구간은 0으로 남습니다.
        assertThat(route.getLegs()).extracting("distanceM").containsExactly(5000, 0, 626);
        assertThat(route.getLegs()).extracting("durationSec").containsExactly(1000, 0, 213);
        // 이어지는 구간의 겹치는 점은 하나만 남깁니다.
        assertThat(route.getRoutePolyline()).isDeepEqualTo(new double[][] {
                {129.041317, 35.11576}, {129.05, 35.1}, {129.06, 35.1}});
    }

    @Test
    void routeKeepsGivenOrder() {
        response = stopsResponse("1", "2");
        CourseRouteResponse route = client.route(NINE, START, END, List.of(VIA_0, VIA_1));
        assertThat(requestedUri).isEqualTo("/tmap/routes/routeSequential30?version=1");
        assertThat(route.getLegs()).hasSize(3);
    }

    @Test
    void routeWithoutStopsUsesPredictionApi() throws Exception {
        response = """
                {"type":"FeatureCollection","features":[
                  {"geometry":{"type":"Point","coordinates":[129.04,35.11]},
                   "properties":{"totalDistance":16825,"totalTime":2061,"pointType":"S"}},
                  {"geometry":{"type":"LineString","coordinates":[[129.04,35.11],[129.16,35.15]]},
                   "properties":{"distance":29,"time":3}}]}
                """;
        CourseRouteResponse route = client.route(NINE, START, END, List.of());

        assertThat(requestedUri).isEqualTo("/tmap/routes/prediction?version=1");
        JsonNode sent = JsonMapper.builder().build().readTree(requestBody).path("routesInfo");
        assertThat(sent.path("predictionType").asString()).isEqualTo("arrival");
        assertThat(sent.path("predictionTime").asString()).isEqualTo("2026-12-20T09:00:00+0900");
        assertThat(route.getTotalDistanceM()).isEqualTo(16825);
        assertThat(route.getLegs()).hasSize(1);
        assertThat(route.getLegs().get(0).getDurationSec()).isEqualTo(2061);
        assertThat(route.getRoutePolyline().length).isEqualTo(2);
    }

    // ---- 도보 경로 ----

    @Test
    void walkSplitsTheRouteAtEachStop() {
        responder = TmapClientTest::walkResponse;
        CourseRouteResponse route = client.walk(START, END, List.of(VIA_0, VIA_1));

        assertThat(requestedUri).isEqualTo("/tmap/routes/pedestrian?version=1");
        JsonNode sent = JsonMapper.builder().build().readTree(requestBody);
        assertThat(sent.path("startX").asString()).isEqualTo("129.0415");
        assertThat(sent.path("endY").asString()).isEqualTo("35.1587");
        assertThat(sent.path("passList").asString()).isEqualTo("129.1187,35.1532_129.0847,35.0517");

        // 구간마다 100m·90초와 20m·15초짜리 길이 하나씩입니다.
        assertThat(route.getLegs()).extracting("distanceM").containsExactly(120, 120, 120);
        assertThat(route.getLegs()).extracting("durationSec").containsExactly(105, 105, 105);
        assertThat(route.getTotalDistanceM()).isEqualTo(360);
        assertThat(route.getTotalDurationSec()).isEqualTo(315);
        assertThat(route.getRoutePolyline()[0]).containsExactly(129.0415, 35.1151);
        assertThat(route.getRoutePolyline()[route.getRoutePolyline().length - 1]).containsExactly(129.1604, 35.1587);
    }

    @Test
    void walkWithoutStopsSendsNoPassList() {
        responder = TmapClientTest::walkResponse;
        assertThat(client.walk(START, END, List.of()).getLegs()).hasSize(1);
        assertThat(requestBody).doesNotContain("passList");
    }

    @Test
    void walkWithMoreThanFiveStopsIsSplitAndJoined() {
        responder = TmapClientTest::walkResponse;
        List<RoutePoint> stops = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            stops.add(point("35.1" + i, "129.1" + i));
        }
        assertThat(client.walk(START, END, stops.subList(0, 5)).getLegs()).hasSize(6);
        assertThat(requestBodies).hasSize(1);
        requestBodies.clear();

        CourseRouteResponse route = client.walk(START, END, stops);
        assertThat(requestBodies).hasSize(2);
        JsonNode first = JsonMapper.builder().build().readTree(requestBodies.get(0));
        JsonNode second = JsonMapper.builder().build().readTree(requestBodies.get(1));
        assertThat(first.path("passList").asString().split("_")).hasSize(5);
        // 여섯 번째 경유지에서 끊고, 거기서 다시 출발합니다.
        assertThat(first.path("endY").asString()).isEqualTo("35.15");
        assertThat(second.path("startY").asString()).isEqualTo("35.15");
        assertThat(second.path("passList").asString()).startsWith("129.16,35.16_").endsWith("_129.19,35.19");
        assertThat(route.getLegs()).hasSize(11);
        assertThat(route.getTotalDistanceM()).isEqualTo(11 * 120);
    }

    @Test
    void walkDoesNotSendTheSamePlaceTwiceInARow() {
        responder = TmapClientTest::walkResponse;
        RoutePoint almostStart = point("35.1151003", "129.0415");
        CourseRouteResponse route = client.walk(START, END, List.of(almostStart, VIA_0, VIA_0));
        assertThat(JsonMapper.builder().build().readTree(requestBody).path("passList").asString())
                .isEqualTo("129.1187,35.1532");
        assertThat(route.getLegs()).extracting("distanceM").containsExactly(0, 120, 0, 120);

        requestBodies.clear();
        CourseRouteResponse still = client.walk(START, START, List.of());
        assertThat(requestBodies).isEmpty();
        assertThat(still.getLegs()).hasSize(1);
        assertThat(still.getTotalDistanceM()).isZero();
        assertThat(still.getRoutePolyline()).isEmpty();
    }

    @Test
    void walkFailuresAreReported() {
        status = 400;
        response = """
                { "error":{ "id":"400", "category":"tmap", "code":"3102",
                  "message":"해당 서비스가 지원되지 않는 구간입니다.([ZeroResults]source and target ...)" }}
                """;
        assertCode(() -> client.walk(START, END, List.of()), ErrorCode.WALK_ROUTE_NOT_FOUND);
        response = response.replace("3102", "1007");
        assertCode(() -> client.walk(START, END, List.of()), ErrorCode.TMAP_UNAVAILABLE);
        status = 200;
        for (String broken : List.of("{}", "not json", walkResponse("{}"),
                walkResponse("{\"passList\":\"1,1\"}").replace("\"time\":90", "\"time\":\"?\""))) {
            response = broken;
            assertCode(() -> client.walk(START, END, List.of(VIA_0)), ErrorCode.TMAP_UNAVAILABLE);
        }
    }

    // ---- 실패 ----

    @Test
    void emptyRouteResponseMeansNoRoad() {
        status = 204;
        assertCode(() -> client.route(NINE, START, END, List.of()), ErrorCode.ROUTE_NOT_FOUND);
        assertCode(() -> client.optimize(NINE, START, END, List.of(VIA_0, VIA_1)), ErrorCode.ROUTE_NOT_FOUND);
    }

    @Test
    void tmapErrorsAndUnknownResponsesAreUnavailable() {
        for (int failed : new int[] {400, 401, 403, 429, 500}) {
            status = failed;
            response = "{\"error\":{\"id\":\"" + failed + "\"}}";
            assertCode(() -> client.searchPlaces("카페", 1), ErrorCode.TMAP_UNAVAILABLE);
            assertCode(() -> client.route(NINE, START, END, List.of(VIA_0)), ErrorCode.TMAP_UNAVAILABLE);
        }
        status = 200;
        for (String broken : List.of("{}", "not json", stopsResponse("1", "1"), stopsResponse("1", "7"),
                stopsResponse("1", "2").replace("\"626\"", "\"?\""))) {
            response = broken;
            assertCode(() -> client.optimize(NINE, START, END, List.of(VIA_0, VIA_1)), ErrorCode.TMAP_UNAVAILABLE);
        }
        response = "{}";
        assertCode(() -> client.searchPlaces("카페", 1), ErrorCode.TMAP_UNAVAILABLE);
        assertCode(() -> client.route(NINE, START, END, List.of()), ErrorCode.TMAP_UNAVAILABLE);
    }

    @Test
    void missingKeyDoesNotCallTmap() {
        TmapClient noKey = new TmapClient(" ", "http://127.0.0.1:" + server.getAddress().getPort() + "/tmap");
        assertCode(() -> noKey.searchPlaces("카페", 1), ErrorCode.TMAP_UNAVAILABLE);
        assertThat(requestedUri).isNull();
    }

    @Test
    void brokenKeyIsNotUsedAndNeverLogged(CapturedOutput output) {
        TmapClient broken = new TmapClient("발급받은-secret-키", "http://127.0.0.1:" + server.getAddress().getPort());
        assertThat(broken.isConfigured()).isFalse();
        assertCode(() -> broken.searchPlaces("카페", 1), ErrorCode.TMAP_UNAVAILABLE);
        assertThat(requestedUri).isNull();
        assertThat(output).contains("TMAP_APP_KEY").doesNotContain("secret");
    }

    @Test
    void longLinesAreThinnedKeepingBothEnds() {
        List<double[]> points = new ArrayList<>();
        for (int i = 0; i < 24_882; i++) {
            points.add(new double[] {i, 0});
        }
        double[][] kept = TmapClient.thin(points);
        assertThat(kept.length).isEqualTo(TmapClient.MAX_LINE_POINTS);
        assertThat(kept[0][0]).isZero();
        assertThat(kept[kept.length - 1][0]).isEqualTo(24_881);
    }

    private static void assertCode(ThrowingCallable call, ErrorCode code) {
        assertThatThrownBy(call).isInstanceOfSatisfying(BusinessException.class,
                ex -> assertThat(ex.getErrorCode()).isEqualTo(code));
    }

    private static RoutePoint point(String lat, String lng) {
        return new RoutePoint(new BigDecimal(lat), new BigDecimal(lng));
    }

    /** 요청에 든 경유지 수만큼 구간을 나눈 도보 응답입니다. 실제처럼 안내 지점(GP)도 섞여 옵니다. */
    private static String walkResponse(String requestBody) {
        JsonNode sent = JsonMapper.builder().build().readTree(requestBody);
        String passList = sent.path("passList").asString("");
        int stops = passList.isEmpty() ? 0 : passList.split("_").length;
        String start = "[%s,%s]".formatted(sent.path("startX").asString("0"), sent.path("startY").asString("0"));
        String end = "[%s,%s]".formatted(sent.path("endX").asString("0"), sent.path("endY").asString("0"));
        StringBuilder features = new StringBuilder("""
                {"geometry":{"type":"Point","coordinates":%s},"properties":{"totalDistance":1,"pointType":"SP"}}""".formatted(start));
        for (int leg = 0; leg <= stops; leg++) {
            features.append("""
                    ,{"geometry":{"type":"LineString","coordinates":[%s,[129.05,35.1]]},"properties":{"distance":100,"time":90}}
                    ,{"geometry":{"type":"Point","coordinates":[129.05,35.1]},"properties":{"pointType":"GP"}}
                    ,{"geometry":{"type":"LineString","coordinates":[[129.05,35.1],%s]},"properties":{"distance":20,"time":15}}
                    ,{"geometry":{"type":"Point","coordinates":%s},"properties":{"pointType":"%s"}}
                    """.formatted(start, end, end, leg == stops ? "EP" : "PP" + (leg + 1)));
        }
        return "{\"type\":\"FeatureCollection\",\"features\":[" + features + "]}";
    }

    /** 출발 → 첫 경유지 → (같은 자리) 둘째 경유지 → 도착. 실제 응답처럼 같은 자리 구간에는 선이 없습니다. */
    private static String stopsResponse(String firstId, String secondId) {
        return """
                {"type":"FeatureCollection",
                 "properties":{"totalDistance":"5626","totalTime":"1213","totalFare":"0"},
                 "features":[
                  {"geometry":{"type":"Point","coordinates":[129.04,35.11]},"properties":{"index":"0","viaPointId":"",
                   "arriveTime":"20261220090000","completeTime":"20261220090000","distance":"0","pointType":"S"}},
                  {"geometry":{"type":"Point","coordinates":[129.05,35.1]},"properties":{"index":"1","viaPointId":"%s",
                   "arriveTime":"20261220091640","completeTime":"20261220091640","distance":"5000","pointType":"B1"}},
                  {"geometry":{"type":"LineString","coordinates":[[129.04131666,35.11576029],[129.05,35.1]]},
                   "properties":{"index":"1","distance":"5000","time":"1000","pointType":"B1"}},
                  {"geometry":{"type":"Point","coordinates":[129.05,35.1]},"properties":{"index":"2","viaPointId":"%s",
                   "arriveTime":"20261220091640","completeTime":"20261220091640","distance":"0","pointType":"B2"}},
                  {"geometry":{"type":"Point","coordinates":[129.06,35.1]},"properties":{"index":"3","viaPointId":"",
                   "arriveTime":"20261220092013","completeTime":"20261220092013","distance":"626","pointType":"E"}},
                  {"geometry":{"type":"LineString","coordinates":[[129.05,35.1],[129.06,35.1]]},
                   "properties":{"index":"3","distance":"626","time":"213","pointType":"E"}}]}
                """.formatted(firstId, secondId);
    }
}
