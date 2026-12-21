package com.masil.localpost.dto;

import java.math.BigDecimal;

import lombok.Getter;
import lombok.NoArgsConstructor;

/** 추천할 장소입니다. TMAP 장소 검색 결과와 필드 이름이 같습니다. sourceType은 TOUR_API(contentId) 또는 TMAP(POI ID)입니다. */
@Getter
@NoArgsConstructor
public class LocalPostPlaceRequest {
    private String sourceType;
    private String externalPlaceId;
    private String placeName;
    private String address;
    private BigDecimal lat;
    private BigDecimal lng;
}
