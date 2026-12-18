package com.masil.content.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import lombok.Builder;
import lombok.Getter;

/** TourAPI 목록에서 tour_spots에 저장할 한 행입니다. content_id가 같으면 갱신합니다. */
@Getter
@Builder
public class TourSpotUpsert {
    private final String contentId;
    private final int contentTypeId;
    private final String regionCode;
    private final String title;
    private final String addr1;
    private final String addr2;
    private final BigDecimal mapx;
    private final BigDecimal mapy;
    private final String firstImage;
    private final String tel;
    private final String modifiedTime;
    private final LocalDateTime modifiedAt;
}
