package com.masil.file.dto;

import com.masil.file.domain.FileDomainType;

import lombok.Builder;
import lombok.Getter;

/** 검증을 마친 files 저장 값입니다. 넣은 뒤 MyBatis가 fileId를 채웁니다. */
@Getter
@Builder
public class FileWrite {
    private Long fileId;
    private final long uploaderId;
    private final FileDomainType domainType;
    private final String originalName;
    private final String storedName;
    private final String storagePath;
    private final String contentType;
    private final long fileSize;
}
