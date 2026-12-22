package com.masil.course.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** 영상에 나온 장소 한 곳입니다. TMAP에서 같은 장소를 찾지 못했으면 place가 null입니다. */
@Getter
@AllArgsConstructor
public class VideoPlaceResponse {
    private final String name;
    private final String region;
    private final Integer seconds;
    private final TmapPlaceResponse place;
}
