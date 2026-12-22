package com.masil.course.dto;

import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** 장소는 영상에 나온 순서입니다. 하나도 찾지 못했으면 빈 목록입니다. */
@Getter
@AllArgsConstructor
public class VideoPlacesResponse {
    private final String videoId;
    private final String title;
    private final List<VideoPlaceResponse> places;
}
