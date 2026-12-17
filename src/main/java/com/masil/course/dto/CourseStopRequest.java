package com.masil.course.dto;

import java.math.BigDecimal;

import lombok.Getter;
import lombok.NoArgsConstructor;

/** 경유지 하나입니다. sourceType은 TOUR_API(contentId) 또는 TMAP(POI ID)입니다. 구간 값은 직전 지점에서 이 지점까지입니다. */
@Getter
@NoArgsConstructor
public class CourseStopRequest {
    private String sourceType;
    private String externalPlaceId;
    private String placeName;
    private String address;
    private BigDecimal lat;
    private BigDecimal lng;
    private Integer legDistanceM;
    private Integer legDurationSec;
}
