package com.masil.guide.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** 모집 글 사진 하나입니다. url은 파일 다운로드 API 경로입니다. */
@Getter
@AllArgsConstructor
public class GuideRecruitImageResponse {
    private final String fileId;
    private final String url;

    public static GuideRecruitImageResponse from(long fileId) {
        return new GuideRecruitImageResponse(Long.toString(fileId), "/api/v1/files/" + fileId + "/download");
    }
}
