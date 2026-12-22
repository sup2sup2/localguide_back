package com.masil.content.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** TourAPI 상세(detailCommon2)에서 쓰는 값입니다. */
@Getter
@AllArgsConstructor
public class TourApiDetail {
    /** 상세 설명이 없으면 null입니다. */
    private final String overview;
    /** 홈페이지 주소가 없으면 빈 문자열입니다. */
    private final String homepage;
}
