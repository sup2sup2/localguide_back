package com.masil.course.dto;

import java.math.BigDecimal;

import lombok.Builder;
import lombok.Getter;

/** 검증을 마친 course_stops 저장 값입니다. stopOrder는 1부터입니다. */
@Getter
@Builder
public class CourseStopWrite {
    private final int stopOrder;
    private final String sourceType;
    private final String externalPlaceId;
    private final String placeName;
    private final String address;
    private final BigDecimal lat;
    private final BigDecimal lng;
    private final Integer legDistanceM;
    private final Integer legDurationSec;
}
