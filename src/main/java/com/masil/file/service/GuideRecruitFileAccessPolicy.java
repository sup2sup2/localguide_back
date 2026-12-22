package com.masil.file.service;

import org.springframework.stereotype.Component;

import com.masil.file.dao.FileDao;
import com.masil.file.domain.FileDomainType;
import com.masil.file.domain.StoredFile;

import lombok.RequiredArgsConstructor;

/**
 * 가이드 모집 글 사진의 다운로드 권한입니다. 숨김이 아닌 모집 글에 붙은 사진은 비회원도 받을 수 있습니다.
 * 아직 글에 붙지 않은 사진과 숨김 글의 사진은 업로더 본인만 받을 수 있습니다.
 */
@Component
@RequiredArgsConstructor
class GuideRecruitFileAccessPolicy implements FileAccessPolicy {
    private final FileDao files;

    @Override
    public FileDomainType domainType() {
        return FileDomainType.GUIDE_RECRUIT;
    }

    @Override
    public boolean canDownload(StoredFile file, Long viewerId) {
        return file.isUploadedBy(viewerId) || files.existsPublicGuideRecruitImage(file.getFileId());
    }
}
