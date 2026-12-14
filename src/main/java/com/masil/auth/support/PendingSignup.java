package com.masil.auth.support;

import java.io.Serial;
import java.io.Serializable;
import java.time.Instant;

import lombok.Getter;

/** 가입 동의를 기다리는 신규 소셜 사용자의 임시 데이터입니다. HTTP 세션에만 저장하고 한 번만 소비합니다. */
@Getter
public class PendingSignup implements Serializable {
    @Serial
    private static final long serialVersionUID = 1L;

    private final String provider;
    private final String providerUserId;
    private final String profileName;
    private final Instant expiresAt;
    private boolean claimed;

    public PendingSignup(String provider, String providerUserId, String profileName, Instant expiresAt) {
        this.provider = provider;
        this.providerUserId = providerUserId;
        this.profileName = profileName;
        this.expiresAt = expiresAt;
    }

    public boolean isExpired(Instant now) {
        return !now.isBefore(expiresAt);
    }

    /** 처음 호출한 요청만 true를 받습니다. 같은 세션으로 동시에 들어온 요청이 둘 다 가입을 진행하지 않게 합니다. */
    public synchronized boolean claim() {
        if (claimed) {
            return false;
        }
        claimed = true;
        return true;
    }
}
