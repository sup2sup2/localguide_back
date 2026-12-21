package com.masil.localpost.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** 추천 글 사진 하나입니다. url은 파일 다운로드 API 경로입니다. */
@Getter
@AllArgsConstructor
public class LocalPostImageResponse {
    private final String fileId;
    private final String url;

    public static LocalPostImageResponse from(long fileId) {
        return new LocalPostImageResponse(Long.toString(fileId), "/api/v1/files/" + fileId + "/download");
    }
}
