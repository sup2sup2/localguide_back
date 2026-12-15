package com.masil.content.dto;

import lombok.Getter;
import lombok.NoArgsConstructor;

/** regions 한 행입니다. TourAPI 지역 코드와 주소를 내부 지역 코드로 바꿀 때 씁니다. */
@Getter
@NoArgsConstructor
public class RegionRow {
    private String regionCode;
    private String sidoCode;
    private String sidoName;
    private String sigunguName;
    private int level;
}
