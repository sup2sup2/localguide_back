package com.masil.auth.service;

import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.clearInvocations;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;

import jakarta.servlet.http.HttpSession;

import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.dao.CannotAcquireLockException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;

import com.masil.auth.dto.Session;
import com.masil.auth.support.PendingSignup;
import com.masil.auth.support.SignupSession;
import com.masil.global.dao.DeadlockRetry;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.masil.user.domain.User;
import com.masil.user.service.UserService;

class SignupServiceTest {
    private UserService users;
    private AuthService sessions;
    private SignupSession signupSession;
    private PlatformTransactionManager transactionManager;
    private SignupService service;

    @BeforeEach
    void setUp() {
        users = mock(UserService.class);
        sessions = mock(AuthService.class);
        signupSession = new SignupSession();
        transactionManager = mock(PlatformTransactionManager.class);
        service = new SignupService(users, sessions, signupSession, transactionManager);
    }

    @Test
    void bothAgreedCreatesUserWithAgreementTimesAndOpensSession() {
        MockHttpSession httpSession = pendingSession(Instant.now().plusSeconds(60));
        User user = new User(7L, "KAKAO", "kakao-1", "새회원", "USER", null, null, null, null);
        when(users.signUp(anyString(), anyString(), anyString(), any(), any())).thenReturn(user);
        Session opened = new Session("7", "access", "refresh");
        when(sessions.open(7L)).thenReturn(opened);

        LocalDateTime before = LocalDateTime.now();
        var result = service.agree(request(httpSession), true, true);
        LocalDateTime after = LocalDateTime.now();

        assertThat(result).containsSame(opened);
        ArgumentCaptor<LocalDateTime> terms = ArgumentCaptor.forClass(LocalDateTime.class);
        ArgumentCaptor<LocalDateTime> privacy = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(users).signUp(eq("kakao"), eq("kakao-1"),
                eq("새회원"), terms.capture(), privacy.capture());
        assertThat(terms.getValue()).isNotNull().isBetween(before, after);
        assertThat(privacy.getValue()).isEqualTo(terms.getValue());
        assertThat(httpSession.isInvalid()).isTrue();
    }

    /** 교착하면 트랜잭션을 롤백하고 새로 엽니다. 임시 세션은 다시 소비하지 않습니다. */
    @Test
    void deadlockedSignupStartsANewTransaction() {
        User user = new User(7L, "KAKAO", "kakao-1", "새회원", "USER", null, null, null, null);
        when(users.signUp(anyString(), anyString(), anyString(), any(), any())).thenThrow(lockFailure(1213))
                .thenReturn(user);
        Session opened = new Session("7", "access", "refresh");
        when(sessions.open(7L)).thenReturn(opened);

        assertThat(service.agree(request(pendingSession(Instant.now().plusSeconds(60))), true, true))
                .containsSame(opened);

        verify(transactionManager, times(2)).getTransaction(any());
        verify(transactionManager).rollback(any());
        verify(transactionManager).commit(any());
        verify(sessions, times(1)).open(7L);
    }

    @Test
    void retriesAreLimitedAndOnlyForDeadlocks() {
        when(users.signUp(anyString(), anyString(), anyString(), any(), any())).thenThrow(lockFailure(1213));
        assertThatThrownBy(() -> service.agree(request(pendingSession(Instant.now().plusSeconds(60))), true, true))
                .isInstanceOf(CannotAcquireLockException.class);
        verify(transactionManager, times(DeadlockRetry.MAX_ATTEMPTS)).rollback(any());

        clearInvocations(transactionManager);
        // 잠금 시간 초과입니다.
        reset(users);
        when(users.signUp(anyString(), anyString(), anyString(), any(), any())).thenThrow(lockFailure(1205));
        assertThatThrownBy(() -> service.agree(request(pendingSession(Instant.now().plusSeconds(60))), true, true))
                .isInstanceOf(CannotAcquireLockException.class);
        verify(transactionManager, times(1)).rollback(any());
        verify(sessions, never()).open(anyLong());
    }

    private static CannotAcquireLockException lockFailure(int errorCode) {
        return new CannotAcquireLockException("lock", new SQLException("lock", "40001", errorCode));
    }

    @Test
    void bothDeclinedDiscardsPendingSignupWithoutCreatingUser() {
        MockHttpSession httpSession = pendingSession(Instant.now().plusSeconds(60));

        var result = service.agree(request(httpSession), false, false);

        assertThat(result).isEmpty();
        assertThat(httpSession.isInvalid()).isTrue();
        verifyNoInteractions(users, sessions);
    }

    @Test
    void onlyOneAgreementIsRejectedAndKeepsTheSession() {
        MockHttpSession httpSession = pendingSession(Instant.now().plusSeconds(60));

        assertError(() -> service.agree(request(httpSession), true, false), ErrorCode.INVALID_REQUEST);
        assertError(() -> service.agree(request(httpSession), false, true), ErrorCode.INVALID_REQUEST);
        assertError(() -> service.agree(request(httpSession), null, true), ErrorCode.INVALID_REQUEST);

        assertThat(httpSession.isInvalid()).isFalse();
        assertThat(httpSession.getAttribute(SignupSession.ATTRIBUTE)).isInstanceOf(PendingSignup.class);
        verifyNoInteractions(users, sessions);
    }

    @Test
    void missingSessionIsExpired() {
        assertError(() -> service.agree(new MockHttpServletRequest(), true, true), ErrorCode.SIGNUP_SESSION_EXPIRED);
        verifyNoInteractions(users, sessions);
    }

    @Test
    void sessionWithoutPendingSignupIsExpired() {
        MockHttpSession httpSession = new MockHttpSession();

        assertError(() -> service.agree(request(httpSession), true, true), ErrorCode.SIGNUP_SESSION_EXPIRED);
        verifyNoInteractions(users, sessions);
    }

    @Test
    void expiredPendingSignupIsRejectedAndDiscarded() {
        MockHttpSession httpSession = pendingSession(Instant.now().minusSeconds(1));

        assertError(() -> service.agree(request(httpSession), true, true), ErrorCode.SIGNUP_SESSION_EXPIRED);
        assertThat(httpSession.isInvalid()).isTrue();
        verifyNoInteractions(users, sessions);
    }

    @Test
    void reusingTheSessionAfterSignupIsRejected() {
        MockHttpSession httpSession = pendingSession(Instant.now().plusSeconds(60));
        User user = new User(7L, "KAKAO", "kakao-1", "새회원", "USER", null, null, null, null);
        when(users.signUp(anyString(), anyString(), anyString(), any(), any())).thenReturn(user);
        when(sessions.open(anyLong())).thenReturn(new Session("7", "access", "refresh"));

        service.agree(request(httpSession), true, true);

        assertError(() -> service.agree(request(httpSession), true, true), ErrorCode.SIGNUP_SESSION_EXPIRED);
        assertError(() -> service.agree(request(httpSession), false, false), ErrorCode.SIGNUP_SESSION_EXPIRED);
        verify(users, times(1)).signUp(anyString(), anyString(), anyString(), any(), any());
        verify(sessions, times(1)).open(anyLong());
    }

    @Test
    void reusingTheSessionAfterCancelIsRejected() {
        MockHttpSession httpSession = pendingSession(Instant.now().plusSeconds(60));

        service.agree(request(httpSession), false, false);

        assertError(() -> service.agree(request(httpSession), true, true), ErrorCode.SIGNUP_SESSION_EXPIRED);
        verifyNoInteractions(users, sessions);
    }

    @Test
    void alreadyClaimedPendingSignupIsRejected() {
        MockHttpSession httpSession = pendingSession(Instant.now().plusSeconds(60));
        // Another request with the same session consumed it first.
        ((PendingSignup) httpSession.getAttribute(SignupSession.ATTRIBUTE)).claim();

        assertError(() -> service.agree(request(httpSession), true, true), ErrorCode.SIGNUP_SESSION_EXPIRED);
        verifyNoInteractions(users, sessions);
    }

    @Test
    void invalidatedSessionIsExpired() {
        MockHttpSession httpSession = pendingSession(Instant.now().plusSeconds(60));
        httpSession.invalidate();

        assertError(() -> service.agree(request(httpSession), true, true), ErrorCode.SIGNUP_SESSION_EXPIRED);
        verifyNoInteractions(users, sessions);
    }

    @Test
    void sessionInvalidatedByConcurrentRequestIsExpiredInsteadOfServerError() {
        MockHttpSession httpSession = pendingSession(Instant.now().plusSeconds(60));
        // The container handed this request the session before another request invalidated it.
        MockHttpServletRequest request = staleRequest(httpSession);
        httpSession.invalidate();

        assertError(() -> service.agree(request, true, true), ErrorCode.SIGNUP_SESSION_EXPIRED);
        assertError(() -> service.agree(request, false, false), ErrorCode.SIGNUP_SESSION_EXPIRED);
        verifyNoInteractions(users, sessions);
    }

    @Test
    void discardIgnoresAlreadyInvalidatedSession() {
        MockHttpSession httpSession = pendingSession(Instant.now().plusSeconds(60));
        MockHttpServletRequest request = staleRequest(httpSession);
        httpSession.invalidate();

        signupSession.discard(request);

        assertThat(httpSession.isInvalid()).isTrue();
    }

    @Test
    void startReplacesTheLoginSessionWithPendingSignupOnly() {
        MockHttpSession loginSession = new MockHttpSession();
        loginSession.setAttribute("oauth-state", "state");
        MockHttpServletRequest request = request(loginSession);

        Instant before = Instant.now();
        signupSession.start(request, "kakao", "kakao-1", "새회원");

        assertThat(loginSession.isInvalid()).isTrue();
        var created = request.getSession(false);
        assertThat(created).isNotNull().isNotSameAs(loginSession);
        assertThat(created.getAttribute("oauth-state")).isNull();
        assertThat(created.getMaxInactiveInterval()).isEqualTo(600);
        var pending = (PendingSignup) created.getAttribute(SignupSession.ATTRIBUTE);
        assertThat(pending.getProvider()).isEqualTo("kakao");
        assertThat(pending.getProviderUserId()).isEqualTo("kakao-1");
        assertThat(pending.getProfileName()).isEqualTo("새회원");
        assertThat(pending.getExpiresAt()).isBetween(before.plus(SignupSession.TTL), Instant.now().plus(SignupSession.TTL));
    }

    private static MockHttpSession pendingSession(Instant expiresAt) {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(SignupSession.ATTRIBUTE, new PendingSignup("kakao", "kakao-1", "새회원", expiresAt));
        return session;
    }

    private static MockHttpServletRequest request(MockHttpSession session) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setSession(session);
        return request;
    }

    /** Unlike MockHttpServletRequest, keeps returning the session even after it is invalidated, as Tomcat can in a race. */
    private static MockHttpServletRequest staleRequest(MockHttpSession session) {
        MockHttpServletRequest request = new MockHttpServletRequest() {
            @Override
            public HttpSession getSession(boolean create) {
                return session;
            }
        };
        request.setSession(session);
        return request;
    }

    private static void assertError(Runnable call, ErrorCode expected) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(BusinessException.class,
                ex -> assertThat(ex.getErrorCode()).isEqualTo(expected));
    }
}
