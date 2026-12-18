package com.masil.content.dto;

import lombok.Builder;
import lombok.Getter;

/** TourAPI 지역기반 관광정보(areaBasedList2) 응답의 항목 하나입니다. 값은 응답 문자열 그대로이고, 없으면 빈 문자열입니다. */
@Getter
@Builder
public class TourApiItem {
    private final String contentId;
    private final String contentTypeId;
    private final String title;
    private final String addr1;
    private final String addr2;
    private final String mapx;
    private final String mapy;
    private final String firstImage;
    private final String tel;
    private final String modifiedTime;
    private final String lDongRegnCd;
    private final String lDongSignguCd;
}
