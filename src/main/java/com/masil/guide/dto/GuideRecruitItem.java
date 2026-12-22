package com.masil.guide.dto;

import java.time.LocalDateTime;
import java.util.List;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** 모집 글 목록의 한 건입니다. 전체 목록과 내 모집 글 목록이 같이 씁니다. */
@Getter
@NoArgsConstructor
public class GuideRecruitItem {
    private String recruitId;
    private String nickname;
    private String regionCode;
    private String regionName;
    private String title;
    private LocalDateTime meetingAt;
    private String meetingPlace;
    private int maxParticipants;
    private int approvedCount;
    private int feeAmount;
    private String status;
    private boolean hidden;
    private LocalDateTime createdAt;
    /** 보여 줄 순서입니다. 없으면 빈 목록입니다. */
    @Setter
    private List<GuideRecruitImageResponse> images = List.of();
}
