package com.masil.course.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** 저장한 코스의 ID입니다. */
@Getter
@AllArgsConstructor
public class CourseIdResponse {
    private final String courseId;
}
