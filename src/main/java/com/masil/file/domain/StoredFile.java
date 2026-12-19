package com.masil.file.domain;

import java.time.LocalDateTime;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** files 한 행입니다. uploaderId는 업로더가 탈퇴하면 null입니다. */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class StoredFile {
    private Long fileId;
    private Long uploaderId;
    private FileDomainType domainType;
    private String originalName;
    private String storedName;
    /** FileStorageService가 쓰는 저장 위치 키입니다. */
    private String storagePath;
    private String contentType;
    private long fileSize;
    private LocalDateTime createdAt;
    private LocalDateTime pendingDeleteAt;

    public boolean isPendingDelete() {
        return pendingDeleteAt != null;
    }

    public boolean isUploadedBy(Long userId) {
        return userId != null && uploaderId != null && uploaderId.equals(userId);
    }
}
