package com.masil.content.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** TourAPI에서 새로 받아 tour_spots에 저장할 값입니다. 받지 못한 값은 null입니다. */
@Getter
@AllArgsConstructor
public class TourSpotCache {
    /** 받았는데 소개글이 없으면 빈 문자열입니다. */
    private final String overview;
    private final String homepage;
    /** {@link TourSpotUsage} JSON입니다. */
    private final String usageInfo;
    /** 사진 주소 배열(JSON)입니다. */
    private final String photos;
}
