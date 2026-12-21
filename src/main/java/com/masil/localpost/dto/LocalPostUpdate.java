package com.masil.localpost.dto;

import java.math.BigDecimal;

import lombok.Builder;
import lombok.Getter;

/** 검증을 마친 추천 글 수정 값입니다. 장소 추천은 courseId가, 코스 추천은 장소 값이 null입니다. */
@Getter
@Builder
public class LocalPostUpdate {
    private final int contentTypeId;
    private final Long courseId;
    private final String placeSource;
    private final String externalPlaceId;
    private final String placeName;
    private final String address;
    private final BigDecimal lat;
    private final BigDecimal lng;
    private final String title;
    private final String content;
}
