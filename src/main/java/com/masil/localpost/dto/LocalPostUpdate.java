package com.masil.localpost.dto;

import java.math.BigDecimal;

import lombok.Builder;
import lombok.Getter;

/** 검증을 마친 추천 글 저장 값입니다. 장소 추천은 courseId가, 코스 추천은 장소 값이 null입니다. 새 글을 넣으면 MyBatis가 postId를 채웁니다. */
@Getter
@Builder
public class LocalPostUpdate {
    private Long postId;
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
