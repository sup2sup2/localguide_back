package com.masil.guide.dto;

import java.time.LocalDateTime;

import lombok.Builder;
import lombok.Getter;

/** 검증을 마친 모집 글 저장 값입니다. 새 글을 넣으면 MyBatis가 recruitId를 채웁니다. */
@Getter
@Builder
public class GuideRecruitWrite {
    private Long recruitId;
    private final Long courseId;
    private final String title;
    private final String description;
    private final LocalDateTime meetingAt;
    private final String meetingPlace;
    private final int maxParticipants;
    private final int feeAmount;
}
