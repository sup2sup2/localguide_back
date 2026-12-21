package com.masil.course.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** 바로 앞 지점에서 이 지점까지의 구간입니다. */
@Getter
@AllArgsConstructor
public class CourseLegResponse {
    private final int distanceM;
    private final int durationSec;
}
