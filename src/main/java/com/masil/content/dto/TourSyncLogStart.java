package com.masil.content.dto;

import lombok.Getter;

/** tour_sync_logs에 RUNNING 행을 넣을 때 쓰는 값입니다. 넣은 뒤 MyBatis가 syncId를 채웁니다. */
@Getter
public class TourSyncLogStart {
    private final String syncType;
    private final String targetDate;
    private Long syncId;

    public TourSyncLogStart(String syncType, String targetDate) {
        this.syncType = syncType;
        this.targetDate = targetDate;
    }
}
