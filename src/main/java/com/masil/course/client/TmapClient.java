package com.masil.course.client;

import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import com.masil.course.dto.CourseLegResponse;
import com.masil.course.dto.CourseOptimizeResponse;
import com.masil.course.dto.CourseRouteResponse;
import com.masil.course.dto.RoutePoint;
import com.masil.course.dto.TmapPlacePageResponse;
import com.masil.course.dto.TmapPlaceResponse;
import com.masil.course.support.StopOrder;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;

import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;

/**
 * TMAP 장소 검색·경로 API를 호출하고 응답을 우리 형식으로 바꿉니다.
 * 키 없음·한도 초과·시간 초과·알 수 없는 응답은 TMAP_UNAVAILABLE, 길이 없으면 ROUTE_NOT_FOUND(도보는
 * WALK_ROUTE_NOT_FOUND)를 던집니다.
 * 로그에는 키, 검색어, 좌표를 남기지 않습니다.
 */
@Slf4j
@Component
public class TmapClient {
    public static final int PLACE_PAGE_SIZE = 20;
    static final int MAX_LINE_POINTS = 5_000;
    /** 도보 경로 API가 한 번에 받는 경유지 수입니다. */
    static final int MAX_WALK_STOPS = 5;
    /** 도보 경로 API는 이어지는 두 지점이 약 0.5m보다 가까우면 거절합니다. 넉넉히 이 거리(m) 안이면 같은 자리로 봅니다. */
    private static final double SAME_PLACE_M = 1;
    /** 섬처럼 걸어서 이어지지 않는 구간일 때 TMAP이 400과 함께 보내는 코드입니다. */
    private static final String NO_WALK_ROUTE = "\"3102\"";
    private static final DateTimeFormatter ROUTE_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmm");
    private static final DateTimeFormatter POINT_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final DateTimeFormatter PREDICTION_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'+0900'");
    private final RestClient placeClient;
    private final RestClient routeClient;
    @Getter
    private final boolean configured;

    public TmapClient(@Value("${masil.tmap.app-key:}") String appKey,
                      @Value("${masil.tmap.base-url:https://apis.openapi.sk.com/tmap}") String baseUrl) {
        String key = ApiKey.usable("TMAP_APP_KEY", appKey);
        configured = !key.isEmpty();
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
        placeClient = restClient(http, baseUrl, key, Duration.ofSeconds(5));
        // 전국을 도는 코스(경유지 10곳)는 응답에 17초까지 걸렸습니다.
        routeClient = restClient(http, baseUrl, key, Duration.ofSeconds(30));
    }

    private static RestClient restClient(HttpClient http, String baseUrl, String appKey, Duration timeout) {
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(timeout);
        return RestClient.builder().requestFactory(factory).baseUrl(baseUrl).defaultHeader("appKey", appKey).build();
    }

    /** 장소 통합 검색입니다. 결과가 없으면 빈 목록입니다. */
    public TmapPlacePageResponse searchPlaces(String keyword, int page) {
        return call("pois", () -> {
            // multiPoint=Y: 주차장·출입구를 빼고 장소마다 하나만 받습니다. 이렇게 받아야 ID가 겹치지 않습니다.
            JsonNode result = placeClient.get().uri(uri -> uri.path("/pois").queryParam("version", 1)
                            .queryParam("searchKeyword", "{keyword}").queryParam("page", page)
                            .queryParam("count", PLACE_PAGE_SIZE).queryParam("multiPoint", "Y")
                            .build(Map.of("keyword", keyword)))
                    .accept(MediaType.APPLICATION_JSON).retrieve().body(JsonNode.class);
            return parsePlaces(result, page);
        });
    }

    /** 경유지 방문 순서를 추천받습니다. 응답에 그 순서의 경로가 함께 옵니다. */
    public CourseOptimizeResponse optimize(LocalDateTime departureTime, RoutePoint departure, RoutePoint arrival,
                                           List<RoutePoint> stops) {
        return call("routeOptimization10", () -> parseStops(post("/routes/routeOptimization10",
                stopsBody(departureTime, departure, arrival, stops)), stops.size()));
    }

    /** 주어진 순서대로 가는 자동차 경로입니다. */
    public CourseRouteResponse route(LocalDateTime departureTime, RoutePoint departure, RoutePoint arrival,
                                     List<RoutePoint> stops) {
        if (stops.isEmpty()) {
            // 다중 경유지 API는 경유지가 하나는 있어야 합니다.
            return call("prediction", () -> parseDirect(post("/routes/prediction",
                    directBody(departureTime, departure, arrival))));
        }
        return call("routeSequential30", () -> parseStops(post("/routes/routeSequential30",
                stopsBody(departureTime, departure, arrival, stops)), stops.size()).getRoute());
    }

    /** 주어진 순서대로 걸어가는 경로입니다. 경유지가 5곳을 넘으면 나눠 부르고 이어 붙입니다. */
    public CourseRouteResponse walk(RoutePoint departure, RoutePoint arrival, List<RoutePoint> stops) {
        List<RoutePoint> all = new ArrayList<>(stops);
        all.addFirst(departure);
        all.addLast(arrival);
        // 앞 지점과 같은 자리인 곳은 보내지 않고, 그 구간을 0으로 채웁니다.
        List<RoutePoint> points = new ArrayList<>();
        List<Integer> samePlaces = new ArrayList<>();
        for (int i = 0; i < all.size(); i++) {
            if (i > 0 && StopOrder.distance(points.getLast(), all.get(i)) < SAME_PLACE_M) {
                samePlaces.add(i - 1);
            } else {
                points.add(all.get(i));
            }
        }
        return call("pedestrian", () -> {
            List<CourseLegResponse> legs = new ArrayList<>();
            List<double[]> line = new ArrayList<>();
            for (int from = 0; from < points.size() - 1; from += MAX_WALK_STOPS + 1) {
                List<RoutePoint> part = points.subList(from, Math.min(from + MAX_WALK_STOPS + 2, points.size()));
                JsonNode result = postWalk(walkBody(part));
                legs.addAll(walkLegs(result, part.size() - 1));
                addLine(line, result);
            }
            samePlaces.forEach(index -> legs.add(index, new CourseLegResponse(0, 0)));
            return new CourseRouteResponse(legs.stream().mapToInt(CourseLegResponse::getDistanceM).sum(),
                    legs.stream().mapToInt(CourseLegResponse::getDurationSec).sum(), List.copyOf(legs), thin(line));
        });
    }

    private JsonNode postWalk(Map<String, Object> body) {
        try {
            return post("/routes/pedestrian", body);
        } catch (RestClientResponseException ex) {
            if (ex.getResponseBodyAsString().contains(NO_WALK_ROUTE)) {
                throw new BusinessException(ErrorCode.WALK_ROUTE_NOT_FOUND);
            }
            throw ex;
        }
    }

    private JsonNode post(String path, Map<String, Object> body) {
        JsonNode result = routeClient.post().uri(uri -> uri.path(path).queryParam("version", 1).build())
                .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                .body(body).retrieve().body(JsonNode.class);
        if (result == null) {
            // 바다 건너처럼 길이 이어지지 않으면 본문 없는 204가 옵니다.
            throw new BusinessException(ErrorCode.ROUTE_NOT_FOUND);
        }
        return result;
    }

    private <T> T call(String api, Supplier<T> request) {
        if (!configured) {
            log.warn("TMAP {} skipped: TMAP_APP_KEY is not set or not usable", api);
            throw new BusinessException(ErrorCode.TMAP_UNAVAILABLE);
        }
        try {
            return request.get();
        } catch (RestClientResponseException ex) {
            log.warn("TMAP {} failed: HTTP {}", api, ex.getStatusCode().value());
            throw new BusinessException(ErrorCode.TMAP_UNAVAILABLE);
        } catch (RestClientException | JacksonException | IllegalStateException ex) {
            // 예외 메시지에는 검색어가 든 URL이 들어갈 수 있어 종류만 남깁니다.
            log.warn("TMAP {} failed: {}", api, ex instanceof IllegalStateException ? ex.getMessage()
                    : ex.getClass().getSimpleName());
            throw new BusinessException(ErrorCode.TMAP_UNAVAILABLE);
        }
    }

    // ---- 요청 본문 (이름은 필수라 채우지만 결과에 영향이 없어 실제 장소 이름을 보내지 않습니다) ----

    private static Map<String, Object> stopsBody(LocalDateTime departureTime, RoutePoint departure, RoutePoint arrival,
                                                 List<RoutePoint> stops) {
        List<Map<String, String>> viaPoints = new ArrayList<>();
        for (RoutePoint stop : stops) {
            // 1부터 셉니다. "0"을 보내면 TMAP이 값이 없는 것으로 보고 400(9401)으로 거절합니다.
            String id = Integer.toString(viaPoints.size() + 1);
            viaPoints.add(Map.of("viaPointId", id, "viaPointName", id, "viaX", stop.getLng().toPlainString(),
                    "viaY", stop.getLat().toPlainString()));
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("startName", "start");
        body.put("startX", departure.getLng().toPlainString());
        body.put("startY", departure.getLat().toPlainString());
        body.put("startTime", departureTime.format(ROUTE_TIME));
        body.put("endName", "end");
        body.put("endX", arrival.getLng().toPlainString());
        body.put("endY", arrival.getLat().toPlainString());
        body.put("searchOption", "0");
        body.put("carType", "1");
        body.put("viaPoints", viaPoints);
        return body;
    }

    private static Map<String, Object> directBody(LocalDateTime departureTime, RoutePoint departure,
                                                  RoutePoint arrival) {
        // predictionType은 "무엇을 예측할지"입니다. 출발 시각을 정해 두고 도착을 예측하므로 arrival입니다.
        return Map.of("routesInfo", Map.of(
                "departure", Map.of("name", "start", "lon", departure.getLng().toPlainString(),
                        "lat", departure.getLat().toPlainString()),
                "destination", Map.of("name", "end", "lon", arrival.getLng().toPlainString(),
                        "lat", arrival.getLat().toPlainString()),
                "predictionType", "arrival",
                "predictionTime", departureTime.format(PREDICTION_TIME)));
    }

    /** 첫 점이 출발, 끝 점이 도착, 사이가 경유지입니다. 걷는 속도는 보내지 않고 TMAP의 기본값을 씁니다. */
    private static Map<String, Object> walkBody(List<RoutePoint> points) {
        RoutePoint start = points.getFirst();
        RoutePoint end = points.getLast();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("startName", "start");
        body.put("startX", start.getLng().toPlainString());
        body.put("startY", start.getLat().toPlainString());
        body.put("endName", "end");
        body.put("endX", end.getLng().toPlainString());
        body.put("endY", end.getLat().toPlainString());
        if (points.size() > 2) {
            body.put("passList", points.subList(1, points.size() - 1).stream()
                    .map(stop -> stop.getLng().toPlainString() + "," + stop.getLat().toPlainString())
                    .collect(Collectors.joining("_")));
        }
        return body;
    }

    // ---- 응답 해석 (모르는 모양이면 IllegalStateException) ----

    static TmapPlacePageResponse parsePlaces(JsonNode result, int page) {
        List<TmapPlaceResponse> places = new ArrayList<>();
        if (result == null) {
            return new TmapPlacePageResponse(places, page, PLACE_PAGE_SIZE, 0, 0);
        }
        JsonNode info = result.path("searchPoiInfo");
        if (!info.isObject()) {
            throw new IllegalStateException("unexpected place response");
        }
        for (JsonNode poi : info.path("pois").path("poi")) {
            // 자동차로 들어가는 입구 좌표를 씁니다. 넓은 관광지는 중심 좌표와 1km까지 차이가 납니다.
            BigDecimal lat = coordinate(poi, "frontLat", "noorLat");
            BigDecimal lng = coordinate(poi, "frontLon", "noorLon");
            String id = poi.path("id").asString("");
            String name = poi.path("name").asString("");
            if (lat != null && lng != null && !id.isBlank() && !name.isBlank()) {
                places.add(new TmapPlaceResponse("TMAP", id, name, address(poi), lat, lng));
            }
        }
        long total = info.path("totalCount").asLong(0);
        return new TmapPlacePageResponse(places, page, PLACE_PAGE_SIZE, total,
                (total + PLACE_PAGE_SIZE - 1) / PLACE_PAGE_SIZE);
    }

    private static BigDecimal coordinate(JsonNode poi, String front, String center) {
        for (String field : List.of(front, center)) {
            try {
                BigDecimal value = new BigDecimal(poi.path(field).asString(""));
                if (value.signum() > 0) {
                    return value;
                }
            } catch (NumberFormatException ignored) {
                // 값이 비어 있으면 다음 좌표를 봅니다.
            }
        }
        return null;
    }

    /** 도로명 주소를 먼저 쓰고, 없으면 지번 주소를 만듭니다. */
    private static String address(JsonNode poi) {
        String road = poi.path("newAddressList").path("newAddress").path(0).path("fullAddressRoad").asString("");
        if (!road.isBlank()) {
            return road.strip();
        }
        List<String> parts = new ArrayList<>();
        for (String field : List.of("upperAddrName", "middleAddrName", "lowerAddrName", "detailAddrName")) {
            String part = poi.path(field).asString("").strip();
            if (!part.isEmpty()) {
                parts.add(part);
            }
        }
        String first = poi.path("firstNo").asString("").strip();
        String second = poi.path("secondNo").asString("").strip();
        if (!parts.isEmpty() && !first.isEmpty() && !first.equals("0")) {
            parts.add(second.isEmpty() || second.equals("0") ? first : first + "-" + second);
        }
        return parts.isEmpty() ? null : String.join(" ", parts);
    }

    /**
     * 최적화·다중 경유지 응답을 읽습니다. 두 응답은 모양이 같습니다.
     * 지점(Point)은 출발, 경유지, 도착 순서로 빠짐없이 오지만 선(LineString)은 앞 지점과 같은 자리면 빠집니다.
     * 그래서 구간 거리·시간은 지점에서 읽고, 선은 지도 경로에만 씁니다.
     */
    static CourseOptimizeResponse parseStops(JsonNode result, int stopCount) {
        List<Integer> order = new ArrayList<>();
        List<CourseLegResponse> legs = new ArrayList<>();
        LocalDateTime leftAt = null;
        for (JsonNode feature : result.path("features")) {
            if (!feature.path("geometry").path("type").asString("").equals("Point")) {
                continue;
            }
            JsonNode point = feature.path("properties");
            if (leftAt != null) {
                long seconds = Duration.between(leftAt, time(point, "arriveTime")).toSeconds();
                legs.add(new CourseLegResponse(number(point, "distance"), Math.toIntExact(seconds)));
                if (order.size() < stopCount) {
                    order.add(point.path("viaPointId").asInt(0) - 1);
                }
            }
            leftAt = time(point, "completeTime");
        }
        boolean everyStopOnce = new HashSet<>(order).size() == stopCount
                && order.stream().allMatch(index -> index >= 0 && index < stopCount);
        if (legs.size() != stopCount + 1 || !everyStopOnce) {
            throw new IllegalStateException("unexpected route response");
        }
        JsonNode total = result.path("properties");
        return new CourseOptimizeResponse(List.copyOf(order), new CourseRouteResponse(number(total, "totalDistance"),
                number(total, "totalTime"), List.copyOf(legs), line(result)));
    }

    static CourseRouteResponse parseDirect(JsonNode result) {
        JsonNode total = result.path("features").path(0).path("properties");
        CourseLegResponse leg = new CourseLegResponse(number(total, "totalDistance"), number(total, "totalTime"));
        return new CourseRouteResponse(leg.getDistanceM(), leg.getDurationSec(), List.of(leg), line(result));
    }

    /** 도보 응답은 길 하나하나가 선(LineString)으로 오고, 경유지에 닿으면 PP로 시작하는 지점이 나옵니다. */
    static List<CourseLegResponse> walkLegs(JsonNode result, int legCount) {
        List<CourseLegResponse> legs = new ArrayList<>();
        int distance = 0;
        int seconds = 0;
        for (JsonNode feature : result.path("features")) {
            JsonNode properties = feature.path("properties");
            if (feature.path("geometry").path("type").asString("").equals("LineString")) {
                distance += number(properties, "distance");
                seconds += number(properties, "time");
            } else if (properties.path("pointType").asString("").matches("PP.*|EP")) {
                legs.add(new CourseLegResponse(distance, seconds));
                distance = 0;
                seconds = 0;
            }
        }
        if (legs.size() != legCount) {
            throw new IllegalStateException("unexpected walk response");
        }
        return legs;
    }

    private static LocalDateTime time(JsonNode point, String field) {
        try {
            return LocalDateTime.parse(point.path(field).asString(""), POINT_TIME);
        } catch (DateTimeParseException ex) {
            throw new IllegalStateException("unexpected route response");
        }
    }

    private static int number(JsonNode node, String field) {
        int value = node.path(field).asInt(-1);
        if (value < 0) {
            throw new IllegalStateException("unexpected route response");
        }
        return value;
    }

    /** 구간별 선을 하나로 잇습니다. 소수 6자리(약 10cm)로 줄이고, 너무 길면 고르게 솎습니다. */
    private static double[][] line(JsonNode result) {
        List<double[]> points = new ArrayList<>();
        addLine(points, result);
        return thin(points);
    }

    private static void addLine(List<double[]> points, JsonNode result) {
        for (JsonNode feature : result.path("features")) {
            JsonNode geometry = feature.path("geometry");
            if (!geometry.path("type").asString("").equals("LineString")) {
                continue;
            }
            for (JsonNode pair : geometry.path("coordinates")) {
                double[] point = {round(pair.path(0).asDouble()), round(pair.path(1).asDouble())};
                if (points.isEmpty() || !Arrays.equals(points.getLast(), point)) {
                    points.add(point);
                }
            }
        }
    }

    /** 첫 점과 끝 점은 남기고 MAX_LINE_POINTS개 이하로 고르게 고릅니다. */
    static double[][] thin(List<double[]> points) {
        if (points.size() <= MAX_LINE_POINTS) {
            return points.toArray(double[][]::new);
        }
        double[][] kept = new double[MAX_LINE_POINTS][];
        for (int i = 0; i < MAX_LINE_POINTS; i++) {
            kept[i] = points.get((int) ((long) i * (points.size() - 1) / (MAX_LINE_POINTS - 1)));
        }
        return kept;
    }

    private static double round(double value) {
        return Math.round(value * 1_000_000) / 1_000_000.0;
    }
}
