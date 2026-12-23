package com.masil.content;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;

import com.masil.MasilApplication;
import com.masil.content.dao.TourSyncLogDao;
import com.masil.content.dto.TourSyncLogStart;

/** 서버를 실제로 한 번 더 띄워, 끝나지 못한 동기화 이력이 정리되는지 봅니다. 테스트 DB(MASIL_DB_PORT=23306)에서만 돌립니다. */
@SpringBootTest(properties = "masil.auth.jwt-secret=YWJjZGVmZ2hpamtsbW5vcHFyc3R1dnd4eXphYmNkZWY=")
@ActiveProfiles("local")
@EnabledIfEnvironmentVariable(named = "MASIL_RUN_MYSQL_TESTS", matches = "true")
// Without an explicit port the local profile falls back to the development DB, which these tests write to.
@EnabledIfEnvironmentVariable(named = "MASIL_DB_PORT", matches = "\\d+")
class TourSyncLogRestartTest {
    @Autowired
    TourSyncLogDao syncLogs;

    @Autowired
    JdbcClient jdbc;

    private final List<Long> syncIds = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        syncIds.forEach(id -> jdbc.sql("DELETE FROM tour_sync_logs WHERE sync_id = :id").param("id", id).update());
    }

    @Test
    void unfinishedLogsAreClosedWhenTheServerStartsAgain() {
        long succeeded = running();
        syncLogs.finish(succeeded, "SUCCESS", 1, 2, 3, null);
        long failed = running();
        syncLogs.finish(failed, "FAILED", 0, 0, 0, "중단: 원래 이유");
        long interrupted = running();

        // 실제 외부 API를 부르지 않도록 키와 정기 실행을 끕니다.
        new SpringApplicationBuilder(MasilApplication.class).run("--spring.profiles.active=local", "--server.port=0",
                "--masil.auth.jwt-secret=YWJjZGVmZ2hpamtsbW5vcHFyc3R1dnd4eXphYmNkZWY=", "--masil.tour-api.key=",
                "--masil.tour-api.initial-load=false", "--masil.tour-api.sync-cron=-", "--masil.toss.client-key=",
                "--masil.toss.secret-key=").close();

        assertThat(column(interrupted, "status")).isEqualTo("FAILED");
        assertThat((String) column(interrupted, "error_message")).startsWith("중단: ");
        // 언제 멈췄는지는 알 수 없으므로 비워 둡니다.
        assertThat(column(interrupted, "finished_at")).isNull();
        assertThat(column(succeeded, "status")).isEqualTo("SUCCESS");
        assertThat(column(succeeded, "error_message")).isNull();
        assertThat(column(failed, "error_message")).isEqualTo("중단: 원래 이유");
    }

    private long running() {
        TourSyncLogStart start = new TourSyncLogStart("MANUAL", null);
        syncLogs.insertRunning(start);
        syncIds.add(start.getSyncId());
        return start.getSyncId();
    }

    private Object column(long syncId, String name) {
        return jdbc.sql("SELECT * FROM tour_sync_logs WHERE sync_id = :id").param("id", syncId).query().singleRow()
                .get(name);
    }
}
