package com.masil.content.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** TourAPI 적재 결과 건수입니다. skipped는 지역을 식별할 수 없어 저장하지 않은 항목 수입니다. */
@Getter
@AllArgsConstructor
public class TourLoadResult {
    private final int inserted;
    private final int updated;
    private final int skipped;
}
