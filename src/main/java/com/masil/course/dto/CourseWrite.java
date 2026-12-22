package com.masil.course.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.masil.course.domain.TravelMode;

import lombok.Builder;
import lombok.Getter;

/** 검증을 마친 travel_courses 저장 값입니다. 넣은 뒤 MyBatis가 courseId를 채웁니다. */
@Getter
@Builder
public class CourseWrite {
    private Long courseId;
    private final long userId;
    private final String title;
    private final String departureName;
    private final BigDecimal departureLat;
    private final BigDecimal departureLng;
    private final String arrivalName;
    private final BigDecimal arrivalLat;
    private final BigDecimal arrivalLng;
    private final LocalDateTime departureTime;
    private final TravelMode travelMode;
    private final int totalDistanceM;
    private final int totalDurationSec;
    private final String routePolyline;
}
