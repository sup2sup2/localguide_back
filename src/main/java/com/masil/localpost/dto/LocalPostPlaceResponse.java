package com.masil.localpost.dto;

import java.math.BigDecimal;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** 장소 추천의 장소입니다. 요청의 place와 필드 이름이 같습니다. */
@Getter
@AllArgsConstructor
public class LocalPostPlaceResponse {
    private final String sourceType;
    private final String externalPlaceId;
    private final String placeName;
    private final String address;
    private final BigDecimal lat;
    private final BigDecimal lng;

    public static LocalPostPlaceResponse from(LocalPostRow post) {
        return new LocalPostPlaceResponse(post.getPlaceSource(), post.getExternalPlaceId(), post.getPlaceName(),
                post.getAddress(), post.getLat(), post.getLng());
    }
}
