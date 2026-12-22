package com.masil.admin.dto;

import com.masil.content.dto.TourSyncResult;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** 수동 동기화 결과 건수입니다. skipped는 지역을 식별할 수 없어 저장하지 않은 항목 수입니다. */
@Getter
@AllArgsConstructor
public class TourSyncRunResponse {
    private final int insertedCount;
    private final int updatedCount;
    private final int hiddenCount;
    private final int skippedCount;

    public static TourSyncRunResponse from(TourSyncResult result) {
        return new TourSyncRunResponse(result.getInserted(), result.getUpdated(), result.getHidden(),
                result.getSkipped());
    }
}
