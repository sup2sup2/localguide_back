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

    void finish(@Param("syncId") long syncId, @Param("status") String status,
                @Param("insertedCount") int insertedCount, @Param("updatedCount") int updatedCount,
                @Param("hiddenCount") int hiddenCount, @Param("errorMessage") String errorMessage);
}
