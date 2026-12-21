package com.masil.file.service;

import org.springframework.stereotype.Component;

import com.masil.file.dao.FileDao;
import com.masil.file.domain.FileDomainType;
import com.masil.file.domain.StoredFile;

import lombok.RequiredArgsConstructor;

/**
 * 채팅 첨부의 다운로드 권한입니다. 업로더 본인과, 이 파일을 첨부한 메시지가 있는 방의 참여자가 받을 수 있습니다.
 * 방을 나간 회원과 비회원은 받을 수 없습니다. 업로더가 탈퇴해도(uploader_id NULL) 참여자는 계속 받을 수 있습니다.
 */
@Component
@RequiredArgsConstructor
class ChatFileAccessPolicy implements FileAccessPolicy {
    private final FileDao files;

    @Override
    public FileDomainType domainType() {
        return FileDomainType.CHAT;
    }

    @Override
    public boolean canDownload(StoredFile file, Long viewerId) {
        if (viewerId == null) {
            return false;
        }
        return file.isUploadedBy(viewerId) || files.existsChatParticipantAccess(file.getFileId(), viewerId);
    }
}
