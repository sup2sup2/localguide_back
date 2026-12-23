package com.masil.content.dto;

import java.math.BigDecimal;
import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;

@Getter
@Builder(toBuilder = true)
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
    /** 대표 사진을 포함한 사진 주소입니다. 없으면 빈 목록입니다. */
    private List<String> photos;
    private String overview;
    /** TourAPI에서 상세 설명을 가져오지 못했거나 TourAPI에 없으면 true입니다. */
    private boolean overviewUnavailable;
    private String tel;
    private String homepage;
    /** TourAPI에서 이용 정보를 가져오지 못했으면 null입니다. */
    private TourSpotUsage usage;
    /** 가까운 순서입니다. 위치를 모르거나 근처에 없으면 빈 목록입니다. */
    private List<NearbySpot> nearbySights;
    private List<NearbySpot> nearbyFoods;

    /** 상세 설명과 홈페이지의 빈 문자열은 TourAPI에 없다는 뜻이고, 응답에서는 null입니다. */
    public static TourSpotDetailResponse of(TourSpotDetail spot, String overview, String homepage) {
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
                .overview(overview == null || overview.isEmpty() ? null : overview)
                .overviewUnavailable(overview == null || overview.isEmpty())
                .tel(spot.getTel())
                .homepage(homepage == null || homepage.isEmpty() ? null : homepage)
                .build();
    }
}
