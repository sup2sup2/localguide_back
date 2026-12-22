package com.masil.content;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;

import com.masil.content.dao.TasteDao;
import com.masil.content.dao.TourSpotDao;
import com.masil.content.domain.TasteLevel;
import com.masil.content.dto.SavedPlace;
import com.masil.content.dto.SpotTaste;
import com.masil.content.dto.TasteSpot;
import com.masil.content.service.SpotTasteService;
import com.masil.user.service.UserService;

/** 취향 계산이 읽는 SQL을 실제 MySQL에서 확인합니다. 테스트 DB(MASIL_DB_PORT=23306)에서만 돌립니다. */
@SpringBootTest(properties = "masil.auth.jwt-secret=YWJjZGVmZ2hpamtsbW5vcHFyc3R1dnd4eXphYmNkZWY=")
@ActiveProfiles("local")
@EnabledIfEnvironmentVariable(named = "MASIL_RUN_MYSQL_TESTS", matches = "true")
// Without an explicit port the local profile falls back to the development DB, which these tests write to.
@EnabledIfEnvironmentVariable(named = "MASIL_DB_PORT", matches = "\\d+")
class TasteDaoTest {
    private static final String PREFIX = "it-taste-";
    /** 실제 관광지가 없는 바다 위 좌표입니다. */
    private static final String LAT = "33.0100000";
    private static final String LNG = "125.0100000";

    @Autowired
    TasteDao tastes;

    @Autowired
    TourSpotDao tourSpots;

    @Autowired
    SpotTasteService service;

    @Autowired
    UserService users;

    @Autowired
    JdbcClient jdbc;

    private final List<Long> userIds = new ArrayList<>();
    private long member;
    private long writer;

    @BeforeEach
    void setUp() {
        member = newUser();
        writer = newUser();
        spot("a", "경주 첨성대공원", 12, "47130", 1);
        spot("b", "첨성대공원식당", 39, "47130", 1);
        spot("c", "숨긴 첨성대공원", 12, "47130", 0);
        spot("d", "다른 이름", 12, "47130", 1);
    }

    @AfterEach
    void cleanUp() {
        // 회원을 지우면 코스와 글, 좋아요가 FK(ON DELETE CASCADE)로 함께 지워집니다.
        userIds.forEach(id -> jdbc.sql("DELETE FROM users WHERE user_id = :id").param("id", id).update());
        jdbc.sql("DELETE FROM tour_spots WHERE content_id LIKE :prefix").param("prefix", PREFIX + "%").update();
    }

    @Test
    void readsOnlyMyCoursesAndVisibleLikes() {
        stop(member, "TMAP", "p1", "첨성대 공원", "경북 경주시 인왕동");
        stop(writer, "TMAP", "p2", "남의 코스 장소", "경북 경주시");
        like(post("시장", 0));
        like(post("숨긴 글", 1));

        List<SavedPlace> stops = tastes.findCoursePlaces(member, 10);
        assertThat(stops).extracting(SavedPlace::getName).containsExactly("첨성대 공원");
        assertThat(stops.getFirst().getLat()).isEqualByComparingTo(LAT);
        assertThat(stops.getFirst().getContentTypeId()).isNull();

        List<SavedPlace> likes = tastes.findLikedPlaces(member, 10);
        assertThat(likes).extracting(SavedPlace::getName).containsExactly("시장");
        assertThat(likes.getFirst().getText()).isEqualTo("시장 본문");
        assertThat(likes.getFirst().getRegionCode()).isEqualTo("47130");
    }

    @Test
    void findsVisibleSpotsByNameNearThePlace() {
        stop(member, "TMAP", "p1", "첨성대 공원", "경북 경주시 인왕동");
        List<SavedPlace> stops = tastes.findCoursePlaces(member, 10);
        assertThat(tastes.findByNameAndPlace(List.of("47130"), stops)).extracting(TasteSpot::getContentId)
                .containsExactlyInAnyOrder(PREFIX + "a", PREFIX + "b");
        assertThat(tastes.findByNameAndPlace(List.of("11110"), stops)).isEmpty();
        assertThat(tastes.findByContentIds(List.of(PREFIX + "d"))).extracting(TasteSpot::getTitle)
                .containsExactly("다른 이름");
    }

    @Test
    void aSavedSpotIsAMatchEvenWithFewRecords() {
        stop(member, "TMAP", "p1", "첨성대 공원", "경북 경주시 인왕동");
        assertThat(taste("a").getLevel()).isEqualTo(TasteLevel.GOOD);
        assertThat(taste("a").isSaved()).isTrue();
        assertThat(taste("b").getLevel()).isEqualTo(TasteLevel.UNKNOWN);
    }

    private SpotTaste taste(String id) {
        long spotId = jdbc.sql("SELECT spot_id FROM tour_spots WHERE content_id = :id").param("id", PREFIX + id)
                .query(Long.class).single();
        return service.find(member, tourSpots.findVisibleDetail(spotId).orElseThrow(), null);
    }

    private void spot(String id, String title, int type, String regionCode, int showFlag) {
        jdbc.sql("""
                INSERT INTO tour_spots (content_id, content_type_id, region_code, title, addr1, mapx, mapy, first_image,
                                        show_flag, modified_time, modified_at, synced_at)
                VALUES (:id, :type, :region, :title, '', :lng, :lat, '', :show, '20261201000000', NOW(), NOW())
                """).param("id", PREFIX + id).param("type", type).param("region", regionCode).param("title", title)
                .param("lng", LNG).param("lat", LAT).param("show", showFlag).update();
    }

    private void stop(long userId, String source, String placeId, String name, String address) {
        jdbc.sql("""
                INSERT INTO travel_courses (user_id, title, departure_name, departure_lat, departure_lng, arrival_name,
                                            arrival_lat, arrival_lng, departure_time)
                VALUES (:user, '취향', '집', 37, 127, '집', 37, 127, NOW())
                """).param("user", userId).update();
        jdbc.sql("""
                INSERT INTO course_stops (course_id, stop_order, source_type, external_place_id, place_name, address,
                                          lat, lng)
                SELECT MAX(course_id), 1, :source, :place, :name, :address, :lat, :lng
                FROM travel_courses WHERE user_id = :user
                """).param("source", source).param("place", placeId).param("name", name).param("address", address)
                .param("lat", LAT).param("lng", LNG).param("user", userId).update();
    }

    private long post(String title, int hidden) {
        jdbc.sql("""
                INSERT INTO local_posts (user_id, region_code, post_type, content_type_id, title, content, is_hidden)
                VALUES (:user, '47130', 'PLACE', 38, :title, '본문', :hidden)
                """).param("user", writer).param("title", title).param("hidden", hidden).update();
        return jdbc.sql("SELECT MAX(post_id) FROM local_posts WHERE user_id = :user").param("user", writer)
                .query(Long.class).single();
    }

    private void like(long postId) {
        jdbc.sql("INSERT INTO likes (post_id, user_id) VALUES (:post, :user)").param("post", postId)
                .param("user", member).update();
    }

    private long newUser() {
        String key = UUID.randomUUID().toString();
        long id = users.signUp("kakao", key, "취향" + key.substring(0, 4), java.time.LocalDateTime.now(),
                java.time.LocalDateTime.now()).getUserId();
        userIds.add(id);
        return id;
    }
}
