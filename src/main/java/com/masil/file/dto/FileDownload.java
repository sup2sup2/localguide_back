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
    /** 브라우저가 저장한 사본을 다시 확인할 때 쓰는 값입니다. 저장하면 안 되는 파일이면 null입니다. */
    private final String etag;
}
