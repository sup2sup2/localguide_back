package com.masil.admin.dto;

import java.time.LocalDateTime;
import java.util.Set;

import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 관리자 회원 목록 조건입니다. nickname은 부분 일치 검색어(최대 12자)이고,
 * verificationStatus는 NONE(인증 기록 없음)·VERIFIED(만료 전)·EXPIRED(만료) 중 하나입니다.
 * 조건이 틀리면 400 INVALID_PAGE_REQUEST입니다. now는 인증 만료를 판단하는 기준 시각입니다.
 */
@Getter
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class AdminUserSearchCondition {
    public static final String NONE = "NONE";
    public static final String VERIFIED = "VERIFIED";
    public static final String EXPIRED = "EXPIRED";
    static final int MAX_NICKNAME_LENGTH = 12;
    private static final Set<String> STATUSES = Set.of(NONE, VERIFIED, EXPIRED);

    private final String nickname;
    private final String verificationStatus;
    private final AdminPageRequest pageRequest;
    private final LocalDateTime now;

    public static AdminUserSearchCondition of(String nickname, String verificationStatus, int page, int size,
                                              LocalDateTime now) {
        nickname = clean(nickname);
        verificationStatus = clean(verificationStatus);
        if ((nickname != null && nickname.codePointCount(0, nickname.length()) > MAX_NICKNAME_LENGTH)
                || (verificationStatus != null && !STATUSES.contains(verificationStatus))) {
            throw new BusinessException(ErrorCode.INVALID_PAGE_REQUEST);
        }
        return new AdminUserSearchCondition(nickname, verificationStatus, AdminPageRequest.of(page, size), now);
    }

    /** MySQL LIKE 패턴입니다. '!'를 이스케이프 문자로 씁니다. */
    public String getNicknamePattern() {
        if (nickname == null) {
            return null;
        }
        return "%" + nickname.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
    }

    public int getSize() {
        return pageRequest.getSize();
    }

    public long getOffset() {
        return pageRequest.getOffset();
    }

    private static String clean(String text) {
        return text == null || text.isBlank() ? null : text.strip();
    }
}
