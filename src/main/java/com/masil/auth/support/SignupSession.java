package com.masil.auth.support;

import java.time.Duration;
import java.time.Instant;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

import org.springframework.stereotype.Component;

import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;

/** 신규 소셜 사용자의 가입 임시 세션(HTTP 세션, 10분, 1회 소비)을 저장·조회·폐기합니다. */
@Component
public class SignupSession {
    public static final String ATTRIBUTE = SignupSession.class.getName() + ".PENDING";
    public static final Duration TTL = Duration.ofMinutes(10);

    /** OAuth 로그인 과정의 세션을 버리고 새 세션에 가입 임시 데이터만 담습니다. */
    public void start(HttpServletRequest request, String provider, String providerUserId, String profileName) {
        discard(request);
        HttpSession session = request.getSession(true);
        session.setMaxInactiveInterval((int) TTL.toSeconds());
        session.setAttribute(ATTRIBUTE, new PendingSignup(provider, providerUserId, profileName,
                Instant.now().plus(TTL)));
    }

    /** 유효한 가입 임시 데이터를 돌려줍니다. 없거나 만료됐으면 세션을 폐기하고 SIGNUP_SESSION_EXPIRED를 던집니다. */
    public PendingSignup find(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session == null) {
            throw new BusinessException(ErrorCode.SIGNUP_SESSION_EXPIRED);
        }
        Object attribute;
        try {
            attribute = session.getAttribute(ATTRIBUTE);
        } catch (IllegalStateException ex) {
            // 같은 세션의 다른 요청이 방금 세션을 무효화했습니다.
            throw new BusinessException(ErrorCode.SIGNUP_SESSION_EXPIRED);
        }
        if (!(attribute instanceof PendingSignup pending) || pending.isExpired(Instant.now())) {
            discard(request);
            throw new BusinessException(ErrorCode.SIGNUP_SESSION_EXPIRED);
        }
        return pending;
    }

    /** 세션을 폐기합니다. 다른 요청이 이미 무효화한 세션이면 아무것도 하지 않습니다. */
    public void discard(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session == null) {
            return;
        }
        try {
            session.invalidate();
        } catch (IllegalStateException ex) {
            // 이미 무효화된 세션입니다. 폐기가 목적이므로 무시합니다.
        }
    }
}
