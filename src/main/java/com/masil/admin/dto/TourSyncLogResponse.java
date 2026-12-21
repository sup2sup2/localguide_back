package com.masil.admin.dto;

import java.time.LocalDateTime;

import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * tour_sync_logs 한 행입니다. syncType은 INITIAL(최초 적재)·SCHEDULED(03:00)·MANUAL(수동),
 * status는 RUNNING·SUCCESS·FAILED이고, targetDate(yyyyMMdd)는 최초 적재면 null입니다.
 */
@Getter
@NoArgsConstructor
public class TourSyncLogResponse {
    private String syncId;
    private String syncType;
    private String targetDate;
    private String status;
    private int insertedCount;
    private int updatedCount;
    private int hiddenCount;
    private String errorMessage;
    private LocalDateTime startedAt;
    private LocalDateTime finishedAt;
}
