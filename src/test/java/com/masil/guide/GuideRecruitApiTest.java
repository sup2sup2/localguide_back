package com.masil.guide;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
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

/** 가이드 모집 글과 참여 신청, 채팅·코스·탈퇴 연동을 실제 서버·MySQL로 돌려 봅니다. 테스트 DB(MASIL_DB_PORT=23306)에서만 돌립니다. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties =
        "masil.auth.jwt-secret=YWJjZGVmZ2hpamtsbW5vcHFyc3R1dnd4eXphYmNkZWY=")
@ActiveProfiles("local")
@EnabledIfEnvironmentVariable(named = "MASIL_RUN_MYSQL_TESTS", matches = "true")
// Without an explicit port the local profile falls back to the development DB, which these tests write to.
@EnabledIfEnvironmentVariable(named = "MASIL_DB_PORT", matches = "\\d+")
class GuideRecruitApiTest {
    private static final String RECRUITS = "/api/v1/guide-recruits";
    private static final LocalDateTime MEETING = LocalDateTime.now().plusDays(3).truncatedTo(ChronoUnit.SECONDS);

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
    private final List<String> recruitIds = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        // 모집 글·신청·코스는 회원을 지울 때 함께 지워지고, 채팅방은 남으므로 따로 지웁니다.
        // 가이드가 탈퇴한 방은 recruit_id가 비므로 그룹방은 room_key로, 1:1 방은 회원 번호로 찾습니다.
        recruitIds.forEach(id -> jdbc.sql("DELETE FROM chat_rooms WHERE room_key = :key").param("key", "group:" + id)
                .update());
        userIds.forEach(id -> jdbc.sql("DELETE FROM chat_rooms WHERE user_low_id = :id OR user_high_id = :id")
                .param("id", id).update());
        userIds.forEach(id -> jdbc.sql("DELETE FROM users WHERE user_id = :id").param("id", id).update());
    }

    @Test
    void onlyVerifiedLocalsRecruitAndAnyoneCanBrowse() throws Exception {
        long guideId = newUser("가이드");
        String guide = token(guideId);
        assertError(send("POST", RECRUITS, null, body("비회원", 2)), 401, "UNAUTHORIZED");
        assertError(send("POST", RECRUITS, guide, body("미인증", 2)), 403, "LOCAL_VERIFICATION_REQUIRED");
        verifyRegion(guideId, "11140");
        assertError(send("POST", RECRUITS, guide, body("다른 지역", 2)), 403, "LOCAL_VERIFICATION_REQUIRED");
        verifyRegion(guideId, "11110");
        assertError(send("POST", RECRUITS, guide, body("지난 모임", 2).replace(MEETING.toString(), "2026-01-01T10:00:00")),
                400, "INVALID_REQUEST");
        assertError(send("POST", RECRUITS, guide, body("정원 없음", 0)), 400, "INVALID_REQUEST");
        assertError(send("POST", RECRUITS, guide, body("\u200B\u3164", 3)), 400, "INVALID_REQUEST");

        String first = create(guide, body("북촌 산책", 2));
        String second = create(guide, body("서촌 산책", 3));

        // 비회원 상세
        JsonNode detail = data(send("GET", RECRUITS + "/" + first, null, null));
        assertThat(detail.path("guideId").asString()).isEqualTo(Long.toString(guideId));
        assertThat(detail.path("regionName").asString()).isEqualTo("서울특별시 종로구");
        assertThat(detail.path("meetingAt").asString()).startsWith(MEETING.toString());
        assertThat(detail.path("feeAmount").asInt()).isEqualTo(5000);
        assertThat(detail.path("status").asString()).isEqualTo("OPEN");
        assertThat(detail.path("approvedCount").asInt()).isZero();
        assertThat(detail.path("editable").asBoolean()).isFalse();
        assertThat(detail.path("myApplication").isNull()).isTrue();
        assertThat(detail.path("course").isNull()).isTrue();

        // 최신순 목록과 지역·상태 필터
        assertThat(listIds("?regionCode=11110")).startsWith(second, first);
        assertThat(listIds("?regionCode=11&size=1")).containsExactly(second);
        assertThat(listIds("?regionCode=11140")).doesNotContain(first, second);
        data(send("PATCH", RECRUITS + "/" + second + "/close", guide, null));
        assertThat(listIds("?status=OPEN")).contains(first).doesNotContain(second);
        assertThat(listIds("?status=CLOSED")).contains(second).doesNotContain(first);
        assertError(send("GET", RECRUITS + "?regionCode=99999", null, null), 400, "INVALID_PAGE_REQUEST");
        assertError(send("GET", RECRUITS + "?status=DONE", null, null), 400, "INVALID_PAGE_REQUEST");

        // 모임 일시가 지난 글은 마감으로 보이고 신청할 수 없습니다.
        jdbc.sql("UPDATE guide_recruits SET meeting_at = '2026-01-01 10:00:00' WHERE recruit_id = :id")
                .param("id", first).update();
        assertThat(listIds("?status=OPEN")).doesNotContain(first);
        assertThat(listIds("?status=CLOSED")).contains(first);
        assertError(send("POST", RECRUITS + "/" + first + "/applications", token(newUser("여행자")), null), 409,
                "RECRUIT_NOT_OPEN");

        // 숨김 글은 작성자에게만 보입니다.
        jdbc.sql("UPDATE guide_recruits SET is_hidden = 1 WHERE recruit_id = :id").param("id", second).update();
        assertError(send("GET", RECRUITS + "/" + second, null, null), 404, "NOT_FOUND");
        assertThat(listIds("")).doesNotContain(second);
        assertThat(data(send("GET", RECRUITS + "/" + second, guide, null)).path("hidden").asBoolean()).isTrue();
        assertThat(data(send("GET", "/api/v1/users/me/recruits", guide, null)).size()).isEqualTo(2);
    }

    @Test
    void applicationApprovalInvitesToGroupRoomUntilFull() throws Exception {
        String guide = verifiedGuide();
        String recruit = create(guide, body("북촌 산책", 1));
        String apply = RECRUITS + "/" + recruit + "/applications";
        String traveler = token(newUser("여행자"));
        String other = token(newUser("동행자"));

        assertError(send("POST", apply, guide, null), 403, "FORBIDDEN");
        assertError(send("POST", apply, null, null), 401, "UNAUTHORIZED");
        String first = data(send("POST", apply, traveler, "{\"message\":\" 같이 가요 \"}")).path("applicationId").asString();
        assertError(send("POST", apply, traveler, null), 409, "ALREADY_APPLIED");
        String second = data(send("POST", apply, other, null)).path("applicationId").asString();

        // 신청자 목록은 작성자만 봅니다.
        assertError(send("GET", apply, traveler, null), 403, "FORBIDDEN");
        JsonNode list = data(send("GET", apply, guide, null));
        assertThat(list.size()).isEqualTo(2);
        assertThat(list.path(0).path("message").asString()).isEqualTo("같이 가요");
        assertThat(list.path(0).path("nickname").asString()).startsWith("여행자");
        assertThat(list.path(1).path("message").isNull()).isTrue();

        // 승인하면 그룹방에 들어가고 안내 메시지가 남습니다.
        assertError(send("PATCH", "/api/v1/guide-applications/" + first + "/approve", other, null), 403, "FORBIDDEN");
        assertThat(approve(guide, first).path("status").asString()).isEqualTo("APPROVED");
        JsonNode room = data(send("GET", "/api/v1/chat/rooms", traveler, null)).path(0);
        assertThat(room.path("roomType").asString()).isEqualTo("GROUP");
        assertThat(room.path("title").asString()).isEqualTo("북촌 산책");
        assertThat(room.path("lastMessage").path("preview").asString()).startsWith("여행자").endsWith("님이 참여했습니다.");
        assertThat(data(send("GET", "/api/v1/chat/rooms", guide, null)).size()).isEqualTo(1);
        assertError(send("PATCH", "/api/v1/guide-applications/" + first + "/reject", guide, null), 409,
                "APPLICATION_NOT_PENDING");

        // 정원이 차면 승인도 신청도 안 됩니다.
        assertError(send("PATCH", "/api/v1/guide-applications/" + second + "/approve", guide, null), 409,
                "RECRUIT_FULL");
        assertError(send("POST", apply, token(newUser("늦은이")), null), 409, "RECRUIT_FULL");

        // 승인된 회원이 취소하면 방에서도 나가고 자리가 납니다.
        data(send("DELETE", apply + "/me", traveler, null));
        assertError(send("DELETE", apply + "/me", traveler, null), 404, "NOT_FOUND");
        assertThat(data(send("GET", "/api/v1/chat/rooms", traveler, null)).size()).isZero();
        approve(guide, second);

        // 정원을 늘리면 취소했던 회원이 다시 신청해 같은 방에 들어갑니다.
        data(send("PUT", RECRUITS + "/" + recruit, guide, body("북촌 산책", 2)));
        assertThat(data(send("POST", apply, traveler, null)).path("applicationId").asString()).isEqualTo(first);
        approve(guide, first);
        assertThat(count("SELECT COUNT(*) FROM chat_rooms WHERE recruit_id = " + recruit)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM chat_participants p JOIN chat_rooms r ON r.room_id = p.room_id"
                + " WHERE r.recruit_id = " + recruit)).isEqualTo(3);

        JsonNode detail = data(send("GET", RECRUITS + "/" + recruit, traveler, null));
        assertThat(detail.path("approvedCount").asInt()).isEqualTo(2);
        assertThat(detail.path("myApplication").path("status").asString()).isEqualTo("APPROVED");
        JsonNode mine = data(send("GET", "/api/v1/users/me/applications", traveler, null)).path(0);
        assertThat(mine.path("recruitId").asString()).isEqualTo(recruit);
        assertThat(mine.path("status").asString()).isEqualTo("APPROVED");
        assertThat(mine.path("recruitStatus").asString()).isEqualTo("OPEN");
    }

    @Test
    void rejectedApplicantCannotReapplyAndApprovedRecruitLimitsEdits() throws Exception {
        String guide = verifiedGuide();
        String recruit = create(guide, body("북촌 산책", 3));
        String path = RECRUITS + "/" + recruit;
        String rejected = token(newUser("거절"));
        String approved = token(newUser("승인"));
        String application = apply(recruit, rejected);
        assertThat(data(send("PATCH", "/api/v1/guide-applications/" + application + "/reject", guide, null))
                .path("status").asString()).isEqualTo("REJECTED");
        assertError(send("POST", path + "/applications", rejected, null), 409, "ALREADY_APPLIED");

        // 승인자가 없으면 모두 고칠 수 있고, 지역은 바꿀 수 없습니다.
        String moved = body("남촌 산책", 3).replace("경복궁역 3번 출구", "남산 입구").replace("5000", "7000");
        assertThat(data(send("PUT", path, guide, moved)).path("meetingPlace").asString()).isEqualTo("남산 입구");
        assertError(send("PUT", path, guide, moved.replace("11110", "11140")), 400, "INVALID_REQUEST");
        assertError(send("PUT", path, approved, moved), 403, "FORBIDDEN");

        // 승인자가 생기면 제목·소개는 고칠 수 있지만 장소·참가비·일시는 고칠 수 없습니다.
        approve(guide, apply(recruit, approved));
        assertThat(data(send("PUT", path, guide, moved.replace("남촌", "새 남촌"))).path("title").asString())
                .isEqualTo("새 남촌 산책");
        assertError(send("PUT", path, guide, body("장소 변경", 3)), 409, "RECRUIT_EDIT_RESTRICTED");
        assertError(send("PUT", path, guide, moved.replace(MEETING.toString(), MEETING.plusHours(1).toString())), 409,
                "RECRUIT_EDIT_RESTRICTED");
    }

    @Test
    void cancelNotifiesRoomsAndKeepsTheRecruit() throws Exception {
        String guide = verifiedGuide();
        String recruit = create(guide, body("북촌 산책", 3));
        String traveler = token(newUser("여행자"));
        String asking = token(newUser("문의자"));
        approve(guide, apply(recruit, traveler));
        String pending = apply(recruit, asking);
        data(send("POST", "/api/v1/chat/rooms/direct", asking,
                "{\"targetUserId\":%d,\"recruitId\":%s}".formatted(userIds.getFirst(), recruit)));

        String path = RECRUITS + "/" + recruit;
        assertError(send("PATCH", path + "/cancel", traveler, null), 403, "FORBIDDEN");
        assertThat(data(send("PATCH", path + "/cancel", guide, null)).path("status").asString()).isEqualTo("CANCELED");

        // 그룹방과 1:1 문의방에 모두 알립니다.
        assertThat(lastPreview(traveler)).isEqualTo("모집이 취소되었습니다");
        assertThat(lastPreview(asking)).isEqualTo("모집이 취소되었습니다");
        assertError(send("PATCH", path + "/cancel", guide, null), 409, "RECRUIT_NOT_OPEN");
        assertError(send("PATCH", path + "/close", guide, null), 409, "RECRUIT_NOT_OPEN");
        assertError(send("PUT", path, guide, body("취소 뒤 수정", 3)), 409, "RECRUIT_NOT_OPEN");
        assertError(send("PATCH", "/api/v1/guide-applications/" + pending + "/approve", guide, null), 409,
                "RECRUIT_NOT_OPEN");
        assertThat(listIds("?status=CANCELED")).contains(recruit);
    }

    /** 마지막 한 자리에 승인을 동시에 보내도 한 명만 들어가고, 나머지는 오류가 아니라 정원 초과로 답합니다. */
    @Test
    void concurrentApprovalsNeverExceedCapacity() throws Exception {
        String guide = verifiedGuide();
        String recruit = create(guide, body("한 자리", 1));
        List<String> applications = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            applications.add(apply(recruit, token(newUser("동시"))));
        }
        List<CompletableFuture<HttpResponse<String>>> calls = applications.stream()
                .map(id -> http.sendAsync(request("PATCH", "/api/v1/guide-applications/" + id + "/approve", guide, null),
                        HttpResponse.BodyHandlers.ofString())).toList();
        List<Integer> statuses = calls.stream().map(call -> call.join().statusCode()).sorted().toList();

        assertThat(statuses).containsExactly(200, 409, 409, 409, 409, 409);
        assertThat(count("SELECT COUNT(*) FROM guide_applications WHERE status = 'APPROVED' AND recruit_id = "
                + recruit)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM chat_participants p JOIN chat_rooms r ON r.room_id = p.room_id"
                + " WHERE r.recruit_id = " + recruit)).isEqualTo(2);
    }

    /** 승인·거절과 취소를 동시에 보내도, 취소됐다고 답한 신청은 취소로 끝나고 그룹방에도 남지 않습니다. */
    @Test
    void canceledApplicationIsNeverApprovedOrRejectedAfterwards() throws Exception {
        String guide = verifiedGuide();
        String recruit = create(guide, body("동시 처리", 100));
        for (int round = 0; round < 20; round++) {
            long travelerId = newUser("동시");
            String traveler = token(travelerId);
            String application = apply(recruit, traveler);
            String decision = "/api/v1/guide-applications/" + application + (round % 2 == 0 ? "/approve" : "/reject");
            var decide = http.sendAsync(request("PATCH", decision, guide, null), HttpResponse.BodyHandlers.ofString());
            var cancel = http.sendAsync(request("DELETE", RECRUITS + "/" + recruit + "/applications/me", traveler, null),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(decide.join().statusCode()).as(decide.join().body()).isIn(200, 409);
            // 거절이 먼저 끝났으면 취소할 신청이 없습니다.
            assertThat(cancel.join().statusCode()).as(cancel.join().body()).isIn(200, 404);
            assertThat(jdbc.sql("SELECT status FROM guide_applications WHERE application_id = :id")
                    .param("id", application).query(String.class).single())
                    .isEqualTo(cancel.join().statusCode() == 200 ? "CANCELED" : "REJECTED");
            assertThat(count("SELECT COUNT(*) FROM chat_participants WHERE user_id = " + travelerId)).isZero();
        }
    }

    @Test
    void ambiguousOrOutOfRangeValuesAreRejected() throws Exception {
        String guide = verifiedGuide();
        String valid = body("북촌 산책", 3);
        String meeting = "\"" + MEETING + "\"";
        for (String invalid : List.of(
                // 시간대가 붙은 일시, 1년 넘게 남은 일시
                valid.replace(meeting, "\"" + MEETING + "Z\""),
                valid.replace(meeting, "\"" + MEETING + "+09:00\""),
                valid.replace(meeting, "\"" + MEETING.plusYears(1) + "\""),
                valid.replace(meeting, "\"9999-12-30T10:00:00\""),
                valid.replace(meeting, "\"+10000-01-01T10:00:00\""),
                valid.replace("5000", "\"\""),
                valid.replace("5000", "1000.9"),
                valid.replace("\"maxParticipants\":3", "\"maxParticipants\":3.5"))) {
            assertThat(invalid).isNotEqualTo(valid);
            assertError(send("POST", RECRUITS, guide, invalid), 400, "INVALID_REQUEST");
        }
        // 참가비를 빼면 무료입니다.
        String free = create(guide, valid.replace(",\"feeAmount\":5000", ""));
        assertThat(data(send("GET", RECRUITS + "/" + free, null, null)).path("feeAmount").asInt()).isZero();
        create(guide, valid.replace(meeting, "\"" + LocalDateTime.now().plusYears(1).minusDays(1) + "\""));
    }

    @Test
    void reapplyingCountsAsANewApplication() throws Exception {
        String guide = verifiedGuide();
        String recruit = create(guide, body("북촌 산책", 3));
        String traveler = token(newUser("여행자"));
        String first = apply(recruit, traveler);
        String other = apply(recruit, token(newUser("동행자")));
        jdbc.sql("UPDATE guide_applications SET created_at = '2026-01-01 10:00:00' WHERE recruit_id = :id")
                .param("id", recruit).update();
        data(send("DELETE", RECRUITS + "/" + recruit + "/applications/me", traveler, null));
        assertThat(apply(recruit, traveler)).isEqualTo(first);

        // 신청 일시가 다시 신청한 때로 바뀌고, 신청한 순서로 보여 주는 목록에서도 뒤로 갑니다.
        JsonNode list = data(send("GET", RECRUITS + "/" + recruit + "/applications", guide, null));
        assertThat(list.path(0).path("applicationId").asString()).isEqualTo(other);
        assertThat(list.path(1).path("applicationId").asString()).isEqualTo(first);
        assertThat(LocalDateTime.parse(list.path(1).path("createdAt").asString()))
                .isAfter(LocalDateTime.now().minusMinutes(5));
    }

    @Test
    void linkedCourseIsPublicAndCannotBeDeletedUntilCanceled() throws Exception {
        String guide = verifiedGuide();
        long courseId = insertCourse(userIds.getFirst());
        long othersCourse = insertCourse(newUser("남"));
        String course = "/api/v1/courses/" + courseId;
        assertError(send("GET", course, null, null), 404, "NOT_FOUND");
        assertError(send("POST", RECRUITS, guide, withCourse(othersCourse)), 404, "NOT_FOUND");

        String recruit = create(guide, withCourse(courseId));
        JsonNode detail = data(send("GET", RECRUITS + "/" + recruit, null, null));
        assertThat(detail.path("course").path("title").asString()).isEqualTo("내 코스");
        assertThat(detail.path("course").path("departureTime").isNull()).isTrue();
        assertThat(send("GET", course, null, null).statusCode()).isEqualTo(200);
        assertError(send("DELETE", course, guide, null), 409, "COURSE_IN_USE");

        // 숨기면 비공개가 되지만 연결은 남아 있습니다.
        jdbc.sql("UPDATE guide_recruits SET is_hidden = 1 WHERE recruit_id = :id").param("id", recruit).update();
        assertError(send("GET", course, null, null), 404, "NOT_FOUND");
        assertError(send("DELETE", course, guide, null), 409, "COURSE_IN_USE");

        // 취소한 글은 연결을 풀 수 없으므로 코스를 지울 수 있고, 글의 연결은 비워집니다.
        data(send("PATCH", RECRUITS + "/" + recruit + "/cancel", guide, null));
        data(send("DELETE", course, guide, null));
        assertThat(data(send("GET", RECRUITS + "/" + recruit, guide, null)).path("course").isNull()).isTrue();
    }

    @Test
    void withdrawalNotifiesUpcomingRecruitsAndDeletesThem() throws Exception {
        String guide = verifiedGuide();
        String upcoming = create(guide, body("앞으로 할 모임", 3));
        String past = create(guide, body("끝난 모임", 3));
        String traveler = token(newUser("여행자"));
        String pastMember = token(newUser("지난회원"));
        approve(guide, apply(upcoming, traveler));
        approve(guide, apply(past, pastMember));
        jdbc.sql("UPDATE guide_recruits SET meeting_at = '2026-01-01 10:00:00' WHERE recruit_id = :id")
                .param("id", past).update();
        // 가이드와의 1:1 문의방은 취소 알림을 받은 뒤 읽기 전용이 됩니다.
        String asking = token(newUser("문의자"));
        data(send("POST", "/api/v1/chat/rooms/direct", asking,
                "{\"targetUserId\":%d,\"recruitId\":%s}".formatted(userIds.getFirst(), upcoming)));

        data(send("DELETE", "/api/v1/users/me", guide, null));

        assertThat(lastPreview(traveler)).isEqualTo("모집이 취소되었습니다");
        assertThat(lastPreview(pastMember)).endsWith("님이 참여했습니다.");
        JsonNode direct = data(send("GET", "/api/v1/chat/rooms", asking, null)).path(0);
        assertThat(direct.path("readOnly").asBoolean()).isTrue();
        assertThat(direct.path("lastMessage").path("preview").asString()).isEqualTo("모집이 취소되었습니다");
        assertThat(count("SELECT COUNT(*) FROM guide_recruits WHERE recruit_id IN (" + upcoming + "," + past + ")"))
                .isZero();
        assertThat(count("SELECT COUNT(*) FROM guide_applications WHERE recruit_id IN (" + upcoming + "," + past + ")"))
                .isZero();

        // 신청자가 탈퇴하면 그 신청만 지워집니다.
        assertThat(data(send("GET", "/api/v1/users/me/applications", traveler, null)).size()).isZero();
    }

    // ---- helpers ----

    private String verifiedGuide() {
        long id = newUser("가이드");
        verifyRegion(id, "11110");
        return token(id);
    }

    private String create(String token, String body) throws Exception {
        String id = data(send("POST", RECRUITS, token, body)).path("recruitId").asString();
        recruitIds.add(id);
        return id;
    }

    private String apply(String recruitId, String token) throws Exception {
        return data(send("POST", RECRUITS + "/" + recruitId + "/applications", token, null)).path("applicationId")
                .asString();
    }

    private JsonNode approve(String guide, String applicationId) throws Exception {
        return data(send("PATCH", "/api/v1/guide-applications/" + applicationId + "/approve", guide, null));
    }

    private String lastPreview(String token) throws Exception {
        return data(send("GET", "/api/v1/chat/rooms", token, null)).path(0).path("lastMessage").path("preview")
                .asString();
    }

    private List<String> listIds(String query) throws Exception {
        List<String> ids = new ArrayList<>();
        data(send("GET", RECRUITS + query, null, null)).path("content")
                .forEach(item -> ids.add(item.path("recruitId").asString()));
        return ids;
    }

    private static String body(String title, int maxParticipants) {
        return """
                {"regionCode":"11110","title":"%s","description":"함께 걸어요","meetingAt":"%s",
                 "meetingPlace":"경복궁역 3번 출구","maxParticipants":%d,"feeAmount":5000}
                """.formatted(title, MEETING, maxParticipants);
    }

    private static String withCourse(long courseId) {
        return body("코스 모임", 3).replaceFirst("\\{", "{\"courseId\":\"" + courseId + "\",");
    }

    private void verifyRegion(long userId, String regionCode) {
        LocalDateTime now = LocalDateTime.now();
        jdbc.sql("""
                REPLACE INTO local_verifications (user_id, region_code, verified_at, expires_at)
                VALUES (:userId, :regionCode, :verifiedAt, :expiresAt)
                """).param("userId", userId).param("regionCode", regionCode)
                .param("verifiedAt", now).param("expiresAt", now.plusDays(90)).update();
    }

    private long insertCourse(long userId) {
        jdbc.sql("""
                INSERT INTO travel_courses (user_id, title, departure_name, departure_lat, departure_lng,
                                            arrival_name, arrival_lat, arrival_lng, departure_time)
                VALUES (:userId, '내 코스', '출발', 37.57, 126.97, '도착', 37.58, 126.98, '2026-12-24 09:00:00')
                """).param("userId", userId).update();
        return count("SELECT MAX(course_id) FROM travel_courses WHERE user_id = " + userId);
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
        JsonNode body = json.readTree(response.body());
        assertThat(body.path("success").asBoolean()).isFalse();
        assertThat(body.path("code").asString()).isEqualTo(code);
    }
}
