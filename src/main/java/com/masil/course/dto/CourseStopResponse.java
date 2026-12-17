package com.masil.course.dto;

import java.math.BigDecimal;

import lombok.Getter;
import lombok.NoArgsConstructor;

/** 코스 상세의 경유지 하나입니다. 매퍼 조회 결과를 그대로 응답에 씁니다. */
@Getter
@NoArgsConstructor
public class CourseStopResponse {
    private int stopOrder;
    private String sourceType;
    private String externalPlaceId;
    private String placeName;
    private String address;
    private BigDecimal lat;
    private BigDecimal lng;
    private Integer legDistanceM;
    private Integer legDurationSec;
}
