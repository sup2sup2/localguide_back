package com.masil.localpost.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import lombok.Getter;
import lombok.NoArgsConstructor;

/** local_posts 한 행입니다. nickname·regionName은 상세 조회에서만 채웁니다. */
@Getter
@NoArgsConstructor
public class LocalPostRow {
    private long postId;
    private long userId;
    private String nickname;
    private String regionCode;
    private String regionName;
    private String postType;
    private int contentTypeId;
    private Long courseId;
    private String placeSource;
    private String externalPlaceId;
    private String placeName;
    private String address;
    private BigDecimal lat;
    private BigDecimal lng;
    private String title;
    private String content;
    private int likeCount;
    private boolean hidden;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
