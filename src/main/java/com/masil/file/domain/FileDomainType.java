package com.masil.file.domain;

import java.util.Set;

/** 파일을 쓰는 기능입니다. 기능마다 올릴 수 있는 확장자(소문자)가 다릅니다. */
public enum FileDomainType {
    /** 현지인 추천 글 사진 */
    LOCAL_POST(Set.of("jpg", "jpeg", "png", "gif", "webp")),
    /** 가이드 모집 글 사진 */
    GUIDE_RECRUIT(Set.of("jpg", "jpeg", "png", "gif", "webp")),
    /** 채팅 첨부 */
    CHAT(Set.of("jpg", "jpeg", "png", "gif", "webp", "pdf", "txt", "zip"));

    private final Set<String> extensions;

    FileDomainType(Set<String> extensions) {
        this.extensions = extensions;
    }

    /** extension은 소문자로 넘깁니다. */
    public boolean allows(String extension) {
        return extensions.contains(extension);
    }
}
