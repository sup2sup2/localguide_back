package com.masil.course.dto;

import java.math.BigDecimal;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** 장소 검색 결과 한 건입니다. 필드 이름이 코스 저장 요청의 경유지와 같아 그대로 담을 수 있습니다. */
@Getter
@AllArgsConstructor
public class TmapPlaceResponse {
    private final String sourceType;
    private final String externalPlaceId;
    private final String placeName;
    private final String address;
    private final BigDecimal lat;
    private final BigDecimal lng;
}
