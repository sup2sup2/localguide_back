package com.masil.course.dto;

import java.time.LocalDateTime;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.OptBoolean;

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
    /** 한국 시간입니다. 시간대(Z)가 붙은 값은 그대로 잘려 저장되지 않도록 받지 않습니다. */
    @JsonFormat(lenient = OptBoolean.FALSE)
    private LocalDateTime departureTime;
    /** CAR(자동차) 또는 WALK(도보)입니다. 없으면 CAR입니다. */
    private String travelMode;
    private List<CourseStopRequest> stops;
    private Integer totalDistanceM;
    private Integer totalDurationSec;
    private List<List<Double>> routePolyline;
}
