package com.masil.course.dto;

import java.math.BigDecimal;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** TMAP에 보내는 지점 좌표(WGS84)입니다. */
@Getter
@AllArgsConstructor
public class RoutePoint {
    private final BigDecimal lat;
    private final BigDecimal lng;
}
