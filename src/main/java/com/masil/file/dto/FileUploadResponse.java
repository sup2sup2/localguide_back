package com.masil.file.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** 업로드 결과입니다. fileId는 문자열로 내보냅니다. */
@Getter
@AllArgsConstructor
public class FileUploadResponse {
    private final String fileId;
    private final String domainType;
    private final String originalName;
    private final String contentType;
    private final long fileSize;
}
