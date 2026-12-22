package com.masil.content.dto;

import java.util.List;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;

/** AI가 정리한 소개에, 조회한 회원의 취향에 맞는지를 붙인 응답입니다. */
@Getter
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class TourSpotGuideResponse {
    private final String headline;
    private final List<SpotGuide.Highlight> highlights;
    private final List<String> recommendedFor;
    /** 계산하지 못했으면 null입니다. */
    private final SpotTaste taste;

    public static TourSpotGuideResponse of(SpotGuide guide, SpotTaste taste) {
        return new TourSpotGuideResponse(guide.getHeadline(), guide.getHighlights(), guide.getRecommendedFor(), taste);
    }
}
