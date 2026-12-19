package com.masil.course.dto;

import java.time.LocalDateTime;
import java.util.List;

import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 코스 저장·수정 요청입니다. 경유지는 배열 순서가 방문 순서입니다.
 * 거리·시간·경로 좌표는 프런트가 다중 경유지 안내(/courses/route) 결과로 받은 값을 그대로 보냅니다.
 * routePolyline은 [경도, 위도] 쌍의 배열입니다.
 */
@Getter
@NoArgsConstructor
public class CourseRequest {
    private String title;
    private CoursePlaceRequest departure;
    private CoursePlaceRequest arrival;
    private LocalDateTime departureTime;
    private List<CourseStopRequest> stops;
    private Integer totalDistanceM;
    private Integer totalDurationSec;
    private List<List<Double>> routePolyline;
}
