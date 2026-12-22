package com.masil.course.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** AI가 영상에서 찾은 장소입니다. 실제로 있는 곳인지는 아직 확인하지 않은 값입니다. */
@Getter
@AllArgsConstructor
public class VideoPlaceCandidate {
    private final String name;
    /** "부산 영도구"처럼 시/도와 시/군/구입니다. 모르면 빈 문자열입니다. */
    private final String region;
    /** 영상에 나온 시각(초)입니다. 모르면 null입니다. */
    private final Integer seconds;
}
