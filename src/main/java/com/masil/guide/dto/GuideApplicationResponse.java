package com.masil.guide.dto;

import java.time.LocalDateTime;

import lombok.Builder;
import lombok.Getter;

/** 참여 신청 한 건입니다. status는 PENDING, APPROVED, REJECTED, CANCELED입니다. */
@Getter
@Builder
public class GuideApplicationResponse {
    private final String applicationId;
    private final String userId;
    private final String nickname;
    private final String message;
    private final String status;
    private final LocalDateTime createdAt;

    public static GuideApplicationResponse from(GuideApplicationRow row) {
        return GuideApplicationResponse.builder()
                .applicationId(Long.toString(row.getApplicationId()))
                .userId(Long.toString(row.getUserId()))
                .nickname(row.getNickname())
                .message(row.getMessage())
                .status(row.getStatus())
                .createdAt(row.getCreatedAt())
                .build();
    }
}
