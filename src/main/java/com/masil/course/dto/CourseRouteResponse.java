package com.masil.course.dto;

import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** legs는 방문 순서대로이며 개수는 경유지 수 + 1입니다(마지막은 도착지까지). routePolyline은 [경도, 위도] 쌍입니다. */
@Getter
@AllArgsConstructor
public class CourseRouteResponse {
    private final int totalDistanceM;
    private final int totalDurationSec;
    private final List<CourseLegResponse> legs;
    private final double[][] routePolyline;
}
