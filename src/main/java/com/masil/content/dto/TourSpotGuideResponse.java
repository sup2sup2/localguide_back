package com.masil.content.dto;

import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 관광공사 소개글을 AI가 정리한 결과입니다. 같은 모양의 JSON으로 받아 tour_spots.ai_guide에 저장합니다. */
@Getter
@NoArgsConstructor
@AllArgsConstructor
public class TourSpotGuideResponse {
    /** 어떤 곳인지 한 줄로 알려 줍니다. */
    private String headline;
    /** 즐길 거리(볼 것, 할 것, 먹을 것)입니다. 한 개 이상입니다. */
    private List<Highlight> highlights;
    /** 추천 대상입니다. 한 개 이상입니다. */
    private List<String> recommendedFor;

    @Getter
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Highlight {
        private String title;
        private String description;
    }
}
