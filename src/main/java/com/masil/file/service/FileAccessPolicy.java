package com.masil.file.service;

import com.masil.file.domain.FileDomainType;
import com.masil.file.domain.StoredFile;

/**
 * domainType별 다운로드 권한 규칙입니다. 기능마다 구현체를 빈으로 하나씩 두면 FileService가 domainType으로 골라 씁니다.
 * 삭제 대기 파일은 이 규칙을 보기 전에 FileService가 막습니다.
 */
public interface FileAccessPolicy {
    FileDomainType domainType();

    /** viewerId는 로그인하지 않았으면 null입니다. */
    boolean canDownload(StoredFile file, Long viewerId);
}
