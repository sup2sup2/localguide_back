package com.masil.localpost.dto;

import java.util.List;

import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 추천 글 저장 값입니다. 장소 추천(PLACE)은 contentTypeId·place·fileIds를, 코스 추천(COURSE)은 courseId를 보냅니다.
 * regionCode(시/군/구 5자리)와 postType은 등록할 때 정하고 바꿀 수 없습니다. 수정 요청에서는 생략할 수 있습니다.
 * fileIds의 순서가 사진 순서이고, 사진이 없으면 빈 배열입니다.
 */
@Getter
@NoArgsConstructor
public class LocalPostRequest {
    private String postType;
    private String regionCode;
    private String title;
    private String content;
    private Integer contentTypeId;
    private LocalPostPlaceRequest place;
    private List<Long> fileIds;
    private Long courseId;
}
