package com.masil.content;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;

import com.masil.content.dao.RegionDao;
import com.masil.content.dao.TourSpotDao;
import com.masil.content.dao.TourSyncLogDao;
import com.masil.content.dto.TourSpotUpsert;
import com.masil.content.dto.TourSyncLogStart;

/** TourAPI 최초 적재가 쓰는 SQL을 실제 MySQL에서 확인합니다. 테스트 DB(MASIL_DB_PORT=23306)에서만 돌립니다. */
@SpringBootTest(properties = "masil.auth.jwt-secret=YWJjZGVmZ2hpamtsbW5vcHFyc3R1dnd4eXphYmNkZWY=")
@ActiveProfiles("local")
@EnabledIfEnvironmentVariable(named = "MASIL_RUN_MYSQL_TESTS", matches = "true")
// Without an explicit port the local profile falls back to the development DB, which these tests write to.
@EnabledIfEnvironmentVariable(named = "MASIL_DB_PORT", matches = "\\d+")
class TourInitialLoadMapperTest {
    private static final String PREFIX = "it-load-";

    @Autowired
    TourSpotDao tourSpots;

    @Autowired
    TourSyncLogDao syncLogs;

    @Autowired
    RegionDao regions;

    @Autowired
    JdbcClient jdbc;

    private final List<Long> syncIds = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        jdbc.sql("DELETE FROM tour_spots WHERE content_id LIKE :prefix").param("prefix", PREFIX + "%").update();
        for (Long syncId : syncIds) {
            jdbc.sql("DELETE FROM tour_sync_logs WHERE sync_id = :id").param("id", syncId).update();
        }
    }

    @Test
    void regionMasterIsReadable() {
        assertThat(regions.findAll()).extracting("regionCode").contains("11", "11620", "12", "36110");
    }

    @Test
    void upsertInsertsThenUpdatesAndClearsOverviewOnlyWhenSourceChanged() {
        String a = PREFIX + "a";
        String b = PREFIX + "b";
        tourSpots.upsertSpots(List.of(spot(a, "첫 제목", "20261201000000"), spot(b, "B", "20261201000000")));
        assertThat(tourSpots.findExistingContentIds(List.of(a, b, PREFIX + "none"))).containsExactlyInAnyOrder(a, b);
        jdbc.sql("UPDATE tour_spots SET overview = '캐시', show_flag = 0 WHERE content_id IN (:ids)")
                .param("ids", List.of(a, b)).update();

        // a는 원본이 바뀌었고 b는 그대로입니다.
        tourSpots.upsertSpots(List.of(spot(a, "바뀐 제목", "20261214174653"), spot(b, "B", "20261201000000")));

        var rowA = row(a);
        var rowB = row(b);
        assertThat(rowA.get("title")).isEqualTo("바뀐 제목");
        assertThat(rowA.get("overview")).isNull();
        assertThat(rowA.get("modified_at")).isEqualTo(LocalDateTime.of(2026, 12, 14, 17, 46, 53));
        assertThat(((Number) rowA.get("show_flag")).intValue()).isEqualTo(1);
        assertThat(rowB.get("overview")).isEqualTo("캐시");
        assertThat(((Number) rowB.get("show_flag")).intValue()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM tour_spots WHERE content_id LIKE :prefix")
                .param("prefix", PREFIX + "%").query(Long.class).single()).isEqualTo(2L);
    }

    @Test
    void syncLogRecordsRunningThenResult() {
        TourSyncLogStart start = new TourSyncLogStart("MANUAL", null);
        syncLogs.insertRunning(start);
        syncIds.add(start.getSyncId());
        assertThat(start.getSyncId()).isNotNull();

        syncLogs.finish(start.getSyncId(), "SUCCESS", 3, 2, 0, "지역을 식별할 수 없어 제외: 1건");

        var log = jdbc.sql("SELECT * FROM tour_sync_logs WHERE sync_id = :id").param("id", start.getSyncId())
                .query().singleRow();
        assertThat(log.get("status")).isEqualTo("SUCCESS");
        assertThat(log.get("inserted_count")).isEqualTo(3);
        assertThat(log.get("updated_count")).isEqualTo(2);
        assertThat(log.get("finished_at")).isNotNull();
        assertThat(syncLogs.existsSuccess("MANUAL")).isTrue();
    }

    @Test
    void hidesOnlyVisibleSpotsAndReadsSyncStates() {
        String a = PREFIX + "a";
        String b = PREFIX + "b";
        tourSpots.upsertSpots(List.of(spot(a, "A", "20261201000000"), spot(b, "B", "20261202000000")));

        assertThat(tourSpots.hideSpots(List.of(a, PREFIX + "none"))).isEqualTo(1);
        assertThat(tourSpots.hideSpots(List.of(a))).isZero();

        assertThat(tourSpots.findSyncStates(List.of(a, b, PREFIX + "none")))
                .extracting("contentId", "modifiedTime", "showFlag").containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple(a, "20261201000000", false),
                        org.assertj.core.groups.Tuple.tuple(b, "20261202000000", true));
    }

    @Test
    void lastSyncedDateIgnoresFailedRuns() {
        // 다른 이력보다 늦은 날짜를 써서 테스트 DB에 남은 이력의 영향을 받지 않게 합니다.
        finishedLog("SCHEDULED", "99991230", "SUCCESS");
        finishedLog("SCHEDULED", "99991231", "FAILED");
        assertThat(syncLogs.findLastSyncedDate()).contains("99991230");
    }

    @Test
    void initialLoadCountsAsSyncedUntilTheDayBeforeItStarted() {
        long id = finishedLog("INITIAL", null, "SUCCESS");
        jdbc.sql("UPDATE tour_sync_logs SET started_at = '9999-03-01 02:00:00' WHERE sync_id = :id").param("id", id)
                .update();
        assertThat(syncLogs.findLastSyncedDate()).contains("99990228");
    }

    private long finishedLog(String type, String targetDate, String status) {
        TourSyncLogStart start = new TourSyncLogStart(type, targetDate);
        syncLogs.insertRunning(start);
        syncIds.add(start.getSyncId());
        syncLogs.finish(start.getSyncId(), status, 0, 0, 0, null);
        return start.getSyncId();
    }

    private java.util.Map<String, Object> row(String contentId) {
        return jdbc.sql("SELECT title, overview, modified_at, show_flag FROM tour_spots WHERE content_id = :id")
                .param("id", contentId).query().singleRow();
    }

    private static TourSpotUpsert spot(String contentId, String title, String modifiedTime) {
        return TourSpotUpsert.builder().contentId(contentId).contentTypeId(12).regionCode("11620").title(title)
                .addr1("서울특별시 관악구").mapx(new BigDecimal("126.9538530")).mapy(new BigDecimal("37.4490170"))
                .modifiedTime(modifiedTime)
                .modifiedAt(LocalDateTime.of(Integer.parseInt(modifiedTime.substring(0, 4)),
                        Integer.parseInt(modifiedTime.substring(4, 6)), Integer.parseInt(modifiedTime.substring(6, 8)),
                        Integer.parseInt(modifiedTime.substring(8, 10)), Integer.parseInt(modifiedTime.substring(10, 12)),
                        Integer.parseInt(modifiedTime.substring(12, 14))))
                .build();
    }
}
