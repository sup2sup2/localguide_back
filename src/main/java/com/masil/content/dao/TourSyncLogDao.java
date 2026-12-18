package com.masil.content.dao;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.masil.content.dto.TourSyncLogStart;

@Mapper
public interface TourSyncLogDao {
    boolean existsSuccess(@Param("syncType") String syncType);

    void insertRunning(TourSyncLogStart start);

    void finish(@Param("syncId") long syncId, @Param("status") String status,
                @Param("insertedCount") int insertedCount, @Param("updatedCount") int updatedCount,
                @Param("hiddenCount") int hiddenCount, @Param("errorMessage") String errorMessage);
}
