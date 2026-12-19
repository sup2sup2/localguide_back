package com.masil.file.dto;

import org.springframework.core.io.Resource;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** 권한 확인을 마친 다운로드 대상입니다. 컨트롤러가 그대로 스트리밍합니다. */
@Getter
@AllArgsConstructor
public class FileDownload {
    private final Resource resource;
    private final String originalName;
    private final String contentType;
    private final long fileSize;
}
