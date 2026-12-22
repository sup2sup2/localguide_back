package com.masil.content.dto;

import com.masil.content.domain.TasteLevel;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;

/** 관광지가 회원의 취향에 맞는지와 그 근거입니다. 조회할 때마다 계산하고 저장하지 않습니다. */
@Getter
@Builder
public class SpotTaste {
    private final TasteLevel level;
    /** 취향을 계산하는 데 쓴 장소 수입니다. */
    private final int placeCount;
    /** 이 관광지를 이미 코스에 담았거나 좋아했는지입니다. */
    private final boolean saved;
    /** 이 관광지의 대표 특징입니다. 알 수 없으면 null입니다. */
    private final String feature;
    /** 이 관광지와 겹치는 특징 중 회원이 가장 많이 담거나 좋아한 것입니다. 없으면 null입니다. */
    private final Count shared;
    /** 회원이 가장 많이 담거나 좋아한 특징입니다. 없으면 null입니다. */
    private final Count usual;
    /** 같은 시/도에서 담거나 좋아한 장소입니다. 없으면 null입니다. */
    private final Count region;

    @Getter
    @AllArgsConstructor
    public static class Count {
        private final String name;
        private final int count;
    }
}
