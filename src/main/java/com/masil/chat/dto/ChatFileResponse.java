package com.masil.chat.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** 메시지에 붙은 파일의 메타데이터입니다. 내려받기는 {@code GET /api/v1/files/{fileId}/download}입니다. */
@Getter
@AllArgsConstructor
public class ChatFileResponse {
    private final String fileId;
    private final String originalName;
    private final String contentType;
    private final long fileSize;
}
