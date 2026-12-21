package com.masil.guide.dto;

import java.time.LocalDateTime;

import lombok.Getter;
import lombok.NoArgsConstructor;

/** 마이페이지의 내 참여 신청 한 건입니다. status는 신청 상태, recruitStatus는 모집 글 상태입니다. */
@Getter
@NoArgsConstructor
public class MyGuideApplicationResponse {
    private String applicationId;
    private String recruitId;
    private String title;
    private String regionName;
    private LocalDateTime meetingAt;
    private String recruitStatus;
    private String status;
    private LocalDateTime createdAt;
}
