package com.masil.file.service;

import org.springframework.stereotype.Component;

import com.masil.file.domain.FileDomainType;
import com.masil.file.domain.StoredFile;

/** 채팅 첨부의 다운로드 권한입니다. */
@Component
class ChatFileAccessPolicy implements FileAccessPolicy {
    @Override
    public FileDomainType domainType() {
        return FileDomainType.CHAT;
    }

    // TODO(F701): chat_messages·chat_participants가 생기면 이 파일을 첨부한 메시지의 방 참여자에게 허용합니다.
    //  지금은 아직 메시지에 첨부할 수 없으므로 업로드한 본인만 허용합니다.
    @Override
    public boolean canDownload(StoredFile file, Long viewerId) {
        return file.isUploadedBy(viewerId);
    }
}
