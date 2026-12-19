package com.masil.course.dto;

import java.math.BigDecimal;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** 코스 상세의 출발지·도착지입니다. */
@Getter
@AllArgsConstructor
public class CoursePointResponse {
    private final String name;
    private final BigDecimal lat;
    private final BigDecimal lng;
}
