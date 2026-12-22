package com.masil.guide.dto;

import lombok.Getter;
import lombok.NoArgsConstructor;

/** 여러 모집 글의 사진을 한 번에 읽을 때의 한 행입니다. */
@Getter
@NoArgsConstructor
public class GuideRecruitImageRow {
    private String recruitId;
    private long fileId;
}
