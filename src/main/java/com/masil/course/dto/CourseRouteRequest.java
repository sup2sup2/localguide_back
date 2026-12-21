package com.masil.course.dto;

import java.time.LocalDateTime;
import java.util.List;

import lombok.Getter;
import lombok.NoArgsConstructor;

/** 순서 최적화·경로 조회 요청입니다. 코스 저장 요청과 필드 이름이 같고, 장소는 좌표만 씁니다. */
@Getter
@NoArgsConstructor
public class CourseRouteRequest {
    private CoursePlaceRequest departure;
    private CoursePlaceRequest arrival;
    private LocalDateTime departureTime;
    private List<CourseStopRequest> stops;
}
