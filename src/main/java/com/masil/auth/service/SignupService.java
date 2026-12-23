package com.masil.auth.service;

import java.time.LocalDateTime;
import java.util.Optional;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import com.masil.auth.dto.Session;
import com.masil.auth.support.PendingSignup;
import com.masil.auth.support.SignupSession;
import com.masil.global.dao.DeadlockRetry;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.masil.user.service.UserService;

import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
public class SignupService {
    private final UserService users;
    private final AuthService sessions;
    private final SignupSession signupSession;
    private final TransactionTemplate transactions;

    public SignupService(UserService users, AuthService sessions, SignupSession signupSession,
                         PlatformTransactionManager transactionManager) {
        this.users = users;
        this.sessions = sessions;
        this.signupSession = signupSession;
        transactions = new TransactionTemplate(transactionManager);
        transactions.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    /**
     * 가입 동의를 처리합니다. 둘 다 동의하면 회원을 만들고 로그인 세션을 열어 돌려주고,
     * 둘 다 거부하면 임시 데이터를 폐기하고 빈 값을 돌려줍니다. 한쪽만 동의하면 세션을 유지한 채 INVALID_REQUEST입니다.
     * <p>
     * 회원 생성과 토큰 발급을 한 트랜잭션으로 묶습니다. 같은 소셜 계정의 동시 가입으로 중복 키가 나면
     * UserService가 기존 회원을 다시 조회하는데, REPEATABLE READ 스냅샷에서는 커밋된 행이 보이지 않으므로 READ COMMITTED를 씁니다.
     * <p>
     * 비슷한 이름의 가입이 겹쳐 교착으로 롤백되면 이 트랜잭션만 처음부터 다시 합니다. 임시 세션은 트랜잭션 밖에서 한 번만
     * 소비하고, 롤백된 회원과 토큰은 남지 않으므로 두 번 만들어지지 않습니다.
     */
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
        Session session = openNewMember(pending, agreedAt);
        log.info("Social sign-up completed for user {}", session.getUserId());
        return Optional.of(session);
    }

    private Session openNewMember(PendingSignup pending, LocalDateTime agreedAt) {
        return DeadlockRetry.run("Social sign-up", () -> transactions.execute(status -> sessions.open(
                users.signUp(pending.getProvider(), pending.getProviderUserId(), pending.getProfileName(), agreedAt,
                        agreedAt).getUserId())));
    }
}
