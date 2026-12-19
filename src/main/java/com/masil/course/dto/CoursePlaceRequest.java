package com.masil.course.dto;

import java.math.BigDecimal;

import lombok.Getter;
import lombok.NoArgsConstructor;

/** 출발지·도착지입니다. 좌표는 WGS84입니다. */
@Getter
@NoArgsConstructor
public class CoursePlaceRequest {
    private String name;
    private BigDecimal lat;
    private BigDecimal lng;
}
