package com.masil.content.dto;

import lombok.Builder;
import lombok.Getter;

/** TourAPI 관광정보 목록(areaBasedList2, areaBasedSyncList2) 응답의 항목 하나입니다. 값은 응답 문자열 그대로이고, 없으면 빈 문자열입니다. */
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
    /** 표출 여부(1=표출, 0=비표출)입니다. 동기화 목록에만 옵니다. */
    private final String showFlag;
}
