package com.masil.course.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.masil.course.domain.TravelMode;

import lombok.Getter;
import lombok.NoArgsConstructor;

/** travel_courses 한 행입니다. */
@Getter
@NoArgsConstructor
public class CourseRow {
    private long courseId;
    private long userId;
    private String title;
    private String departureName;
    private BigDecimal departureLat;
    private BigDecimal departureLng;
    private String arrivalName;
    private BigDecimal arrivalLat;
    private BigDecimal arrivalLng;
    private LocalDateTime departureTime;
    private TravelMode travelMode;
    private int totalDistanceM;
    private int totalDurationSec;
    private String routePolyline;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
