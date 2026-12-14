package com.masil.auth.service;

import java.time.LocalDateTime;
import java.util.Optional;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.masil.auth.dto.Session;
import com.masil.auth.support.PendingSignup;
import com.masil.auth.support.SignupSession;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.masil.user.domain.User;
import com.masil.user.service.UserService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
@RequiredArgsConstructor
public class SignupService {
    private final UserService users;
    private final AuthService sessions;
    private final SignupSession signupSession;

    /**
     * 가입 동의를 처리합니다. 둘 다 동의하면 회원을 만들고 로그인 세션을 열어 돌려주고,
     * 둘 다 거부하면 임시 데이터를 폐기하고 빈 값을 돌려줍니다. 한쪽만 동의하면 세션을 유지한 채 INVALID_REQUEST입니다.
     * 회원 생성과 토큰 발급을 한 트랜잭션으로 묶습니다. 같은 소셜 계정의 동시 가입으로 중복 키가 나면
     * UserService가 기존 회원을 다시 조회하는데, REPEATABLE READ 스냅샷에서는 커밋된 행이 보이지 않으므로 READ COMMITTED를 씁니다.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Optional<Session> agree(HttpServletRequest request, Boolean termsAgreed, Boolean privacyAgreed) {
        PendingSignup pending = signupSession.find(request);
        if (termsAgreed == null || privacyAgreed == null || !termsAgreed.equals(privacyAgreed)) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST);
        }
        if (!pending.claim()) {
            throw new BusinessException(ErrorCode.SIGNUP_SESSION_EXPIRED);
        }
        signupSession.discard(request);
        if (!termsAgreed) {
            return Optional.empty();
        }
        LocalDateTime agreedAt = LocalDateTime.now();
        User user = users.signUp(pending.getProvider(), pending.getProviderUserId(), pending.getProfileName(),
                agreedAt, agreedAt);
        log.info("Social sign-up completed for user {}", user.getUserId());
        return Optional.of(sessions.open(user.getUserId()));
    }
}
