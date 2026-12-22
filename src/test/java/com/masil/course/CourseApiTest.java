package com.masil.course;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;

import com.masil.auth.service.AuthService;
import com.masil.user.service.UserService;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** 코스 API를 실제 서버·MySQL로 한 바퀴 돌려 봅니다. 테스트 DB(MASIL_DB_PORT=23306)에서만 돌립니다. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "masil.auth.jwt-secret=YWJjZGVmZ2hpamtsbW5vcHFyc3R1dnd4eXphYmNkZWY=",
        // PC에 키가 설정되어 있어도 테스트에서는 실제 TMAP과 Gemini를 부르지 않습니다.
        "masil.tmap.app-key=", "masil.gemini.api-key="})
@ActiveProfiles("local")
@EnabledIfEnvironmentVariable(named = "MASIL_RUN_MYSQL_TESTS", matches = "true")
// Without an explicit port the local profile falls back to the development DB, which these tests write to.
@EnabledIfEnvironmentVariable(named = "MASIL_DB_PORT", matches = "\\d+")
class CourseApiTest {
    @LocalServerPort
    int port;

    @Autowired
    UserService users;

    @Autowired
    AuthService sessions;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    ObjectMapper json;

    private final HttpClient http = HttpClient.newHttpClient();
    private final List<Long> userIds = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        // 회원을 지우면 코스·경유지·추천 글이 FK(ON DELETE CASCADE)로 함께 지워집니다.
        userIds.forEach(id -> jdbc.sql("DELETE FROM users WHERE user_id = :id").param("id", id).update());
    }

    @Test
    void courseLifecycleFollowsOwnershipAndPublicLinkRules() throws Exception {
        long ownerId = newUser();
        String owner = token(ownerId);
        String other = token(newUser());

        // 저장 → 작성자 조회
        var created = send("POST", "/api/v1/courses", owner, body("첫 코스", """
                [{"sourceType":"TOUR_API","externalPlaceId":"126081","placeName":"태종대","address":"부산 영도구",
                  "lat":35.0517,"lng":129.0847,"legDistanceM":9800,"legDurationSec":1500},
                 {"sourceType":"TMAP","externalPlaceId":"poi-1","placeName":"흰여울마을","lat":35.078,"lng":129.045}]
                """));
        assertThat(created.statusCode()).isEqualTo(200);
        String courseId = data(created).path("courseId").asString();
        String path = "/api/v1/courses/" + courseId;

        JsonNode mine = data(send("GET", path, owner, null));
        assertThat(mine.path("editable").asBoolean()).isTrue();
        assertThat(mine.path("departureTime").asString()).isEqualTo("2026-12-20T09:00:00");
        assertThat(mine.path("routePolyline").size()).isEqualTo(2);
        assertThat(mine.path("stops").size()).isEqualTo(2);
        assertThat(mine.path("stops").path(0).path("stopOrder").asInt()).isEqualTo(1);
        assertThat(mine.path("stops").path(0).path("placeName").asString()).isEqualTo("태종대");

        // 공개 연결이 없으면 남과 비회원에게는 없는 코스
        assertError(send("GET", path, other, null), 404, "NOT_FOUND");
        assertError(send("GET", path, null, null), 404, "NOT_FOUND");
        assertError(send("PUT", path, other, body("남의 수정", "[]")), 404, "NOT_FOUND");
        assertError(send("POST", "/api/v1/courses", null, body("비회원", "[]")), 401, "UNAUTHORIZED");

        // 수정: 경유지를 통째로 바꿉니다.
        var updated = send("PUT", path, owner, body("고친 코스", """
                [{"sourceType":"TMAP","externalPlaceId":"poi-9","placeName":"감천문화마을","lat":35.097,"lng":129.010}]
                """));
        assertThat(updated.statusCode()).isEqualTo(200);
        assertThat(data(updated).path("title").asString()).isEqualTo("고친 코스");
        assertThat(data(updated).path("stops").size()).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM course_stops WHERE course_id = " + courseId)).isEqualTo(1);

        // 추천 글에 연결하면 공개: 출발 시각은 빼고 보여 주고, 남은 수정할 수 없습니다(403).
        long postId = linkPost(ownerId, Long.parseLong(courseId));
        JsonNode shared = data(send("GET", path, null, null));
        assertThat(shared.path("editable").asBoolean()).isFalse();
        assertThat(shared.path("departureTime").isNull()).isTrue();
        assertThat(shared.path("stops").size()).isEqualTo(1);
        assertError(send("PUT", path, other, body("남의 수정", "[]")), 403, "FORBIDDEN");
        assertError(send("DELETE", path, other, null), 403, "FORBIDDEN");
        assertError(send("DELETE", path, owner, null), 409, "COURSE_IN_USE");

        // 글이 숨겨지면 다시 비공개, 그래도 연결이 남아 있으니 삭제는 409
        jdbc.sql("UPDATE local_posts SET is_hidden = 1 WHERE post_id = :id").param("id", postId).update();
        assertError(send("GET", path, null, null), 404, "NOT_FOUND");
        assertError(send("DELETE", path, owner, null), 409, "COURSE_IN_USE");

        // 마이페이지 목록
        JsonNode list = data(send("GET", "/api/v1/users/me/courses", owner, null));
        assertThat(list.size()).isEqualTo(1);
        assertThat(list.path(0).path("courseId").asString()).isEqualTo(courseId);
        assertThat(list.path(0).path("stopCount").asInt()).isEqualTo(1);

        // 글을 지운 뒤에는 삭제할 수 있고, 경유지도 함께 지워집니다.
        jdbc.sql("DELETE FROM local_posts WHERE post_id = :id").param("id", postId).update();
        assertThat(send("DELETE", path, owner, null).statusCode()).isEqualTo(200);
        assertError(send("GET", path, owner, null), 404, "NOT_FOUND");
        assertThat(count("SELECT COUNT(*) FROM course_stops WHERE course_id = " + courseId)).isZero();
    }

    @Test
    void travelModeIsSavedAndReturned() throws Exception {
        String owner = token(newUser());
        String walk = body("걷는 코스", "[]").replace("\"stops\"", "\"travelMode\":\"WALK\",\"stops\"");
        String path = "/api/v1/courses/" + data(send("POST", "/api/v1/courses", owner, walk)).path("courseId").asString();
        assertThat(data(send("GET", path, owner, null)).path("travelMode").asString()).isEqualTo("WALK");
        assertThat(data(send("GET", "/api/v1/users/me/courses", owner, null)).path(0).path("travelMode").asString())
                .isEqualTo("WALK");

        // 이동 수단을 보내지 않으면 자동차로 저장합니다.
        assertThat(data(send("PUT", path, owner, body("자동차 코스", "[]"))).path("travelMode").asString()).isEqualTo("CAR");
        assertError(send("PUT", path, owner, walk.replace("WALK", "BUS")), 400, "INVALID_REQUEST");
        assertError(send("POST", "/api/v1/courses/route", owner, walk), 503, "TMAP_UNAVAILABLE");
    }

    @Test
    void tmapEndpointsNeedLoginAndReportMissingKey() throws Exception {
        String user = token(newUser());
        String route = """
                {"departure":{"lat":35.1151,"lng":129.0415},"arrival":{"lat":35.1587,"lng":129.1604},
                 "departureTime":"2026-12-20T09:00:00",
                 "stops":[{"lat":35.1532,"lng":129.1187},{"lat":35.0517,"lng":129.0847}]}
                """;
        assertError(send("GET", "/api/v1/tmap/places?keyword=cafe", null, null), 401, "UNAUTHORIZED");
        assertError(send("POST", "/api/v1/courses/route", null, route), 401, "UNAUTHORIZED");
        assertError(send("POST", "/api/v1/courses/optimize", null, route), 401, "UNAUTHORIZED");

        assertError(send("GET", "/api/v1/tmap/places?keyword=cafe", user, null), 503, "TMAP_UNAVAILABLE");
        assertError(send("POST", "/api/v1/courses/route", user, route), 503, "TMAP_UNAVAILABLE");
        assertError(send("POST", "/api/v1/courses/optimize", user, route), 503, "TMAP_UNAVAILABLE");
        assertError(send("GET", "/api/v1/tmap/places", user, null), 400, "INVALID_REQUEST");

        String video = "{\"videoUrl\":\"https://youtu.be/Rs6KqKhL_7k\"}";
        assertError(send("POST", "/api/v1/courses/video-places", null, video), 401, "UNAUTHORIZED");
        assertError(send("POST", "/api/v1/courses/video-places", user, video), 503, "VIDEO_ANALYSIS_UNAVAILABLE");
        assertError(send("POST", "/api/v1/courses/video-places", user, "{}"), 400, "INVALID_REQUEST");
        assertError(send("POST", "/api/v1/courses/route", user, "{}"), 400, "INVALID_REQUEST");
    }

    @Test
    void invalidCourseRequestsAreRejected() throws Exception {
        String owner = token(newUser());
        StringBuilder eleven = new StringBuilder("[");
        for (int i = 0; i < 11; i++) {
            eleven.append(i == 0 ? "" : ",").append("""
                    {"sourceType":"TMAP","externalPlaceId":"p%d","placeName":"장소","lat":35,"lng":129}""".formatted(i));
        }
        eleven.append("]");

        assertError(send("POST", "/api/v1/courses", owner, body("열한 곳", eleven.toString())), 400, "INVALID_REQUEST");
        assertError(send("POST", "/api/v1/courses", owner, "{\"title\":\"출발지 없음\"}"), 400, "INVALID_REQUEST");
        assertError(send("POST", "/api/v1/courses", owner, "not json"), 400, "INVALID_REQUEST");
        assertError(send("GET", "/api/v1/courses/abc", owner, null), 400, "INVALID_REQUEST");
        String stop = "[{\"externalPlaceId\":\"p1\",\"placeName\":\"장소\",\"lat\":35,\"lng\":129}]";
        assertError(send("POST", "/api/v1/courses", owner, body("출처 없음", stop)), 400, "INVALID_REQUEST");
        String valid = body("출발 시각", "[]");
        for (String time : List.of("+10000-01-01T09:00:00", "0999-12-31T09:00:00", "2026-12-20T09:00:00Z")) {
            String invalid = valid.replace("2026-12-20T09:00:00", time);
            assertError(send("POST", "/api/v1/courses", owner, invalid), 400, "INVALID_REQUEST");
            assertError(send("POST", "/api/v1/courses/route", owner, invalid), 400, "INVALID_REQUEST");
        }
        assertThat(count("SELECT COUNT(*) FROM travel_courses WHERE user_id = " + userIds.get(0))).isZero();
    }

    /** 경유지가 없던 코스들에 동시에 경유지를 넣어도 교착으로 실패하지 않습니다. */
    @Test
    void coursesAreUpdatedConcurrently() throws Exception {
        String owner = token(newUser());
        for (int round = 0; round < 8; round++) {
            List<String> paths = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                paths.add("/api/v1/courses/" + data(send("POST", "/api/v1/courses", owner, body("동시", "[]")))
                        .path("courseId").asString());
            }
            // 첫 번째는 빈 코스에 넣고, 두 번째는 이웃한 코스들의 경유지를 늘립니다.
            for (int count = 1; count <= 2; count++) {
                String stops = "[" + String.join(",", Collections.nCopies(count,
                        "{\"sourceType\":\"TMAP\",\"externalPlaceId\":\"p\",\"placeName\":\"장소\",\"lat\":35,\"lng\":129}")) + "]";
                List<CompletableFuture<HttpResponse<String>>> calls = paths.stream()
                        .map(path -> http.sendAsync(request("PUT", path, owner, body("동시 수정", stops)),
                                HttpResponse.BodyHandlers.ofString())).toList();
                for (var call : calls) {
                    assertThat(data(call.join()).path("stops").size()).isEqualTo(count);
                }
            }
        }
    }

    private long newUser() {
        LocalDateTime now = LocalDateTime.now();
        long id = users.signUp("google", UUID.randomUUID().toString(), "코스회원", now, now).getUserId();
        userIds.add(id);
        return id;
    }

    private String token(long userId) {
        return sessions.open(userId).getAccessToken();
    }

    private long linkPost(long userId, long courseId) {
        jdbc.sql("""
                INSERT INTO local_posts (user_id, region_code, post_type, content_type_id, course_id, title, content)
                VALUES (:userId, '26200', 'COURSE', 25, :courseId, '[테스트] 코스 추천', '본문')
                """).param("userId", userId).param("courseId", courseId).update();
        return jdbc.sql("SELECT MAX(post_id) FROM local_posts WHERE user_id = :userId").param("userId", userId)
                .query(Long.class).single();
    }

    private static String body(String title, String stops) {
        return """
                {"title":"%s","departure":{"name":"부산역","lat":35.1151,"lng":129.0415},
                 "arrival":{"name":"해운대","lat":35.1587,"lng":129.1604},"departureTime":"2026-12-20T09:00:00",
                 "stops":%s,"totalDistanceM":31000,"totalDurationSec":4200,
                 "routePolyline":[[129.0415,35.1151],[129.1604,35.1587]]}
                """.formatted(title, stops);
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
        JsonNode body = json.readTree(response.body());
        assertThat(body.path("success").asBoolean()).isFalse();
        assertThat(body.path("code").asString()).isEqualTo(code);
    }
}
