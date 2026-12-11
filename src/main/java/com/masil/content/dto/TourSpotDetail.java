package com.masil.content.dto;

import java.math.BigDecimal;

import lombok.Getter;
import lombok.NoArgsConstructor;

/** 관광 정보 상세 조회 결과(tour_spots + regions)입니다. */
@Getter
@NoArgsConstructor
public class TourSpotDetail {
    private Long spotId;
    private String contentId;
    private Integer contentTypeId;
    private String regionCode;
    private String regionName;
    private String title;
    private String addr1;
    private String addr2;
    private BigDecimal mapx;
    private BigDecimal mapy;
    private String firstImage;
    private String overview;
    private String tel;
    private String homepage;
}
