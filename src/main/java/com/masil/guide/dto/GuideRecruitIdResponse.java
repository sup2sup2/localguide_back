package com.masil.guide.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** 등록한 모집 글의 ID입니다. */
@Getter
@AllArgsConstructor
public class GuideRecruitIdResponse {
    private final String recruitId;
}
