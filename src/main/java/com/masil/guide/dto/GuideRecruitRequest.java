package com.masil.guide.dto;

import java.time.LocalDateTime;

import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 모집 글 저장 값입니다. regionCode(시/군/구 5자리)는 등록할 때 정하고 바꿀 수 없으며, 수정 요청에서는 생략할 수 있습니다.
 * courseId는 연결할 내 코스이고 없으면 생략합니다. feeAmount(원, 표시 전용)를 생략하면 0입니다.
 */
@Getter
@NoArgsConstructor
public class GuideRecruitRequest {
    private String regionCode;
    private Long courseId;
    private String title;
    private String description;
    private LocalDateTime meetingAt;
    private String meetingPlace;
    private Integer maxParticipants;
    private Integer feeAmount;
}
