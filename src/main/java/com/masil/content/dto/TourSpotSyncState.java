package com.masil.content.dto;

import lombok.Getter;
import lombok.NoArgsConstructor;

/** 변경분 동기화에서 이미 반영한 항목을 가려내는 데 쓰는 tour_spots의 현재 상태입니다. */
@Getter
@NoArgsConstructor
public class TourSpotSyncState {
    private String contentId;
    private String modifiedTime;
    private boolean showFlag;
}
