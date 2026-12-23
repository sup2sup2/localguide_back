package com.masil.content.dao;

import java.util.Optional;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.masil.content.dto.TourSyncLogStart;

@Mapper
public interface TourSyncLogDao {
    boolean existsSuccess(@Param("syncType") String syncType);

    /** 마지막으로 성공한 실행이 반영한 날짜(yyyyMMdd)입니다. 성공한 실행이 없으면 빈 값입니다. */
    Optional<String> findLastSyncedDate();

    void insertRunning(TourSyncLogStart start);

    /** 가장 최근 이력의 번호입니다. 이력이 없으면 0입니다. */
    long findLastId();

    /** 번호가 lastId 이하인 RUNNING을 FAILED로 바꿉니다. 언제 멈췄는지 모르므로 finished_at은 비워 둡니다. 바꾼 행 수를 돌려줍니다. */
    int failUnfinished(@Param("lastId") long lastId, @Param("errorMessage") String errorMessage);

    void finish(@Param("syncId") long syncId, @Param("status") String status,
                @Param("insertedCount") int insertedCount, @Param("updatedCount") int updatedCount,
                @Param("hiddenCount") int hiddenCount, @Param("errorMessage") String errorMessage);
}
