package com.masil.content.dto;

import lombok.Getter;
import lombok.NoArgsConstructor;

/** 어떤 관광지 근처의 다른 관광지입니다. */
@Getter
@NoArgsConstructor
public class NearbySpot {
    private String spotId;
    private Integer contentTypeId;
    private String title;
    private String addr1;
    private String firstImage;
    /** 직선거리(m)입니다. */
    private Integer distance;
}
