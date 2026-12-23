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
    /** 추가 사진 주소 배열(JSON)입니다. TourAPI에서 아직 받지 않았으면 null입니다. */
    private String photos;
    /** TourAPI에서 아직 받지 않았으면 null, 받았는데 없으면 빈 문자열입니다. */
    private String overview;
    /** AI가 정리한 소개(JSON)입니다. 아직 만들지 않았으면 null입니다. */
    private String aiGuide;
    /** 이용 정보(JSON)입니다. TourAPI에서 아직 받지 않았으면 null입니다. */
    private String usageInfo;
    private String tel;
    /** TourAPI에서 아직 받지 않았으면 null, 받았는데 없으면 빈 문자열입니다. */
    private String homepage;
}
