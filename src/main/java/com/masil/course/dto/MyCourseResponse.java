package com.masil.course.dto;

import java.time.LocalDateTime;

import com.masil.course.domain.TravelMode;

import lombok.Getter;
import lombok.NoArgsConstructor;

/** 마이페이지 "내 여행 코스" 목록의 한 줄입니다. */
@Getter
@NoArgsConstructor
public class MyCourseResponse {
    private String courseId;
    private String title;
    private String departureName;
    private String arrivalName;
    private int stopCount;
    private TravelMode travelMode;
    private int totalDurationSec;
    private LocalDateTime createdAt;
}
