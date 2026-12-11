package com.masil.content.dto;

import java.math.BigDecimal;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
@AllArgsConstructor
public class TourSpotDetailResponse {
    private String spotId;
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
    /** TourAPI에서 상세 설명을 가져오지 못했으면 true입니다. */
    private boolean overviewUnavailable;
    private String tel;
    private String homepage;

    public static TourSpotDetailResponse of(TourSpotDetail spot, String overview) {
        return TourSpotDetailResponse.builder()
                .spotId(Long.toString(spot.getSpotId()))
                .contentId(spot.getContentId())
                .contentTypeId(spot.getContentTypeId())
                .regionCode(spot.getRegionCode())
                .regionName(spot.getRegionName())
                .title(spot.getTitle())
                .addr1(spot.getAddr1())
                .addr2(spot.getAddr2())
                .mapx(spot.getMapx())
                .mapy(spot.getMapy())
                .firstImage(spot.getFirstImage())
                .overview(overview)
                .overviewUnavailable(overview == null)
                .tel(spot.getTel())
                .homepage(spot.getHomepage())
                .build();
    }
}
