package com.masil.guide.dto;

import java.time.LocalDateTime;
import java.util.List;

import com.masil.course.dto.CourseResponse;

import lombok.Builder;
import lombok.Getter;

/**
 * 모집 글 상세입니다. guideId는 가이드에게 1:1 문의 방을 열 때 targetUserId로 씁니다.
 * myApplication은 보는 회원의 신청이고, 신청한 적이 없거나 비회원이면 null입니다.
 */
@Getter
@Builder
public class GuideRecruitResponse {
    private final String recruitId;
    private final String guideId;
    private final String nickname;
    private final boolean editable;
    private final boolean hidden;
    private final String regionCode;
    private final String regionName;
    private final String title;
    private final String description;
    private final LocalDateTime meetingAt;
    private final String meetingPlace;
    private final int maxParticipants;
    private final int approvedCount;
    private final int feeAmount;
    private final String status;
    /** 보여 줄 순서입니다. 없으면 빈 목록입니다. */
    private final List<GuideRecruitImageResponse> images;
    private final CourseResponse course;
    private final GuideApplicationResponse myApplication;
    private final LocalDateTime createdAt;
    private final LocalDateTime updatedAt;
}
