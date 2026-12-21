package com.masil.guide.dto;

import java.time.LocalDateTime;

import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * guide_recruits 한 행입니다. nickname과 regionName은 잠금 조회에서는 비어 있습니다.
 * status는 모임 일시가 지난 OPEN 글이면 CLOSED로 읽습니다.
 */
@Getter
@NoArgsConstructor
public class GuideRecruitRow {
    private long recruitId;
    private long userId;
    private String nickname;
    private String regionCode;
    private String regionName;
    private Long courseId;
    private String title;
    private String description;
    private LocalDateTime meetingAt;
    private String meetingPlace;
    private int maxParticipants;
    private int feeAmount;
    private String status;
    private boolean hidden;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    /** 숨김 글은 작성자에게만 보입니다. viewerId는 로그인하지 않았으면 null입니다. */
    public boolean isVisibleTo(Long viewerId) {
        return !hidden || (viewerId != null && viewerId == userId);
    }
}
