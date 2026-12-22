package com.masil.content.dto;

import java.math.BigDecimal;

import lombok.Getter;
import lombok.NoArgsConstructor;

/** 회원이 코스에 담았거나, 좋아요를 누른 추천 글의 장소입니다. */
@Getter
@NoArgsConstructor
public class SavedPlace {
    /** TOUR_API 또는 TMAP입니다. 코스를 소개한 추천 글은 null입니다. */
    private String sourceType;
    /** TOUR_API이면 관광지의 content_id입니다. */
    private String externalPlaceId;
    /** 장소 이름입니다. 코스를 소개한 추천 글은 글 제목입니다. */
    private String name;
    private String address;
    private BigDecimal lat;
    private BigDecimal lng;
    /** 추천 글에만 있습니다. */
    private Integer contentTypeId;
    private String regionCode;
    /** 추천 글의 제목과 본문입니다. */
    private String text;
}
