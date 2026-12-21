package com.masil.course.dto;

import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** stopOrder는 요청한 stops의 0부터 시작하는 위치를 추천 방문 순서로 늘어놓은 것입니다. route는 그 순서로 갈 때의 경로입니다. */
@Getter
@AllArgsConstructor
public class CourseOptimizeResponse {
    private final List<Integer> stopOrder;
    private final CourseRouteResponse route;
}
