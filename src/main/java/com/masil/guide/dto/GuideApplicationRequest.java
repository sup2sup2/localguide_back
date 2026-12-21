package com.masil.guide.dto;

import lombok.Getter;
import lombok.NoArgsConstructor;

/** 참여 신청 값입니다. message(신청 한마디)는 500자까지이고 생략할 수 있습니다. */
@Getter
@NoArgsConstructor
public class GuideApplicationRequest {
    private String message;
}
