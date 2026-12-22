package com.masil.course.dto;

import java.time.LocalDateTime;
import java.util.List;

import com.masil.course.domain.TravelMode;

import lombok.Builder;
import lombok.Getter;
import tools.jackson.databind.JsonNode;

/**
 * 코스 상세입니다. editable은 작성자일 때 true입니다.
 * 공개 연결로 본 사람(작성자가 아님)에게는 departureTime이 null입니다. (docs/features/courses.md 코스 조회 권한)
 */
@Getter
@Builder
public class CourseResponse {
    private final String courseId;
    private final String title;
    private final boolean editable;
    private final CoursePointResponse departure;
    private final CoursePointResponse arrival;
    private final LocalDateTime departureTime;
    private final TravelMode travelMode;
    private final int totalDistanceM;
    private final int totalDurationSec;
    private final JsonNode routePolyline;
    private final List<CourseStopResponse> stops;
    private final LocalDateTime createdAt;
    private final LocalDateTime updatedAt;
}
