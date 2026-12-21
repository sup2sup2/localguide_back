package com.masil.content.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** TourAPI 변경분 동기화 결과 건수입니다. skipped는 지역을 식별할 수 없어 저장하지 않은 항목 수입니다. */
@Getter
@AllArgsConstructor
public class TourSyncResult {
    private final int inserted;
    private final int updated;
    private final int hidden;
    private final int skipped;
}
