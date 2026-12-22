package com.masil.course.dto;

import java.time.LocalDateTime;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.OptBoolean;

import lombok.Getter;
import lombok.NoArgsConstructor;

/** 순서 최적화·경로 조회 요청입니다. 코스 저장 요청과 필드 이름이 같고, 장소는 좌표만 씁니다. */
@Getter
@NoArgsConstructor
public class CourseRouteRequest {
    private CoursePlaceRequest departure;
    private CoursePlaceRequest arrival;
    /** 한국 시간입니다. 시간대(Z)가 붙은 값은 그대로 잘려 저장되지 않도록 받지 않습니다. */
    @JsonFormat(lenient = OptBoolean.FALSE)
    private LocalDateTime departureTime;
    /** CAR(자동차) 또는 WALK(도보)입니다. 없으면 CAR입니다. */
    private String travelMode;
    private List<CourseStopRequest> stops;
}
