package com.masil.content.dto;

import java.time.LocalDateTime;

import lombok.Getter;
import lombok.NoArgsConstructor;

/** 통합 목록의 카드 한 건입니다. 카드 키는 (source, id)입니다. */
@Getter
@NoArgsConstructor
public class ContentItem {
    private String source;
    private String id;
    private String title;
    private String regionCode;
    private String regionName;
    private Integer contentTypeId;
    private String address;
    private String thumbnailUrl;
    private LocalDateTime sortAt;
    private Integer likeCount;
    private Integer commentCount;
    /** 코스 추천(F201·F401) 연동 전까지는 항상 null입니다. */
    private CourseSummary courseSummary;
}
