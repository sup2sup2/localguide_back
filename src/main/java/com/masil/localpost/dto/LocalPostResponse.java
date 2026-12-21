package com.masil.localpost.dto;

import java.time.LocalDateTime;
import java.util.List;

import com.masil.course.dto.CourseResponse;

import lombok.Builder;
import lombok.Getter;

/**
 * 추천 글 상세입니다. editable은 작성자일 때, liked는 보는 회원이 좋아요를 눌렀을 때 true입니다.
 * 장소 추천은 place를, 코스 추천은 course를 채우고 다른 쪽은 null입니다. 사진이 없으면 images는 빈 배열입니다.
 */
@Getter
@Builder
public class LocalPostResponse {
    private final String postId;
    private final String postType;
    private final String nickname;
    private final boolean editable;
    private final boolean hidden;
    private final String regionCode;
    private final String regionName;
    private final int contentTypeId;
    private final String title;
    private final String content;
    private final LocalPostPlaceResponse place;
    private final CourseResponse course;
    private final List<LocalPostImageResponse> images;
    private final int likeCount;
    private final boolean liked;
    private final LocalDateTime createdAt;
    private final LocalDateTime updatedAt;
}
