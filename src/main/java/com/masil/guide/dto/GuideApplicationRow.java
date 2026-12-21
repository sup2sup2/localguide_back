package com.masil.guide.dto;

import java.time.LocalDateTime;

import lombok.Getter;
import lombok.NoArgsConstructor;

/** guide_applications 한 행과 신청한 회원의 닉네임입니다. */
@Getter
@NoArgsConstructor
public class GuideApplicationRow {
    private long applicationId;
    private long recruitId;
    private long userId;
    private String nickname;
    private String message;
    private String status;
    private LocalDateTime createdAt;
}
