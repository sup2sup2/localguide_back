package com.masil.guide.dto;

import java.time.LocalDateTime;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.OptBoolean;

import com.masil.guide.support.WholeNumberDeserializer;

import lombok.Getter;
import lombok.NoArgsConstructor;
import tools.jackson.databind.annotation.JsonDeserialize;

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
    /** 한국 시간입니다. 시간대(Z)가 붙은 값은 그대로 잘려 저장되지 않도록 받지 않습니다. */
    @JsonFormat(lenient = OptBoolean.FALSE)
    private LocalDateTime meetingAt;
    private String meetingPlace;
    @JsonDeserialize(using = WholeNumberDeserializer.class)
    private Integer maxParticipants;
    @JsonDeserialize(using = WholeNumberDeserializer.class)
    private Integer feeAmount;
    /** 올려 둔 사진(GUIDE_RECRUIT)을 보여 줄 순서로 10장까지 보냅니다. 생략하면 등록은 사진 없이 하고, 수정은 사진을 그대로 둡니다. */
    private List<Long> fileIds;
}
