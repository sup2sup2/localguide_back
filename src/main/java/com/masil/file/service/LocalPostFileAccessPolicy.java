package com.masil.file.service;

import org.springframework.stereotype.Component;

import com.masil.file.domain.FileDomainType;
import com.masil.file.domain.StoredFile;

/** 추천 글 사진의 다운로드 권한입니다. */
@Component
class LocalPostFileAccessPolicy implements FileAccessPolicy {
    @Override
    public FileDomainType domainType() {
        return FileDomainType.LOCAL_POST;
    }

    // TODO(F401): local_post_images가 생기면 숨김이 아닌 추천 글에 연결된 사진은 비회원도 받을 수 있게 합니다.
    //  지금은 아직 글에 연결할 수 없으므로 업로드한 본인만 허용합니다.
    @Override
    public boolean canDownload(StoredFile file, Long viewerId) {
        return file.isUploadedBy(viewerId);
    }
}
