package com.masil.global.dao;

import java.sql.SQLException;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;

import org.springframework.dao.PessimisticLockingFailureException;

import lombok.extern.slf4j.Slf4j;

/**
 * 교착으로 롤백된 트랜잭션을 처음부터 다시 합니다. 트랜잭션 밖에서 불러야 합니다(트랜잭션은 action 안에서 열고 닫습니다).
 * 안에서 부르면 이미 롤백된 트랜잭션을 이어 쓰게 됩니다.
 */
@Slf4j
public final class DeadlockRetry {
    /** 다시 하는 횟수까지 더한 전체 시도 횟수입니다. */
    public static final int MAX_ATTEMPTS = 5;
    private static final int MYSQL_DEADLOCK = 1213;

    private DeadlockRetry() {
    }

    /** name은 로그에 남길 작업 이름입니다. 끝내 교착하면 마지막 예외를 그대로 던집니다. */
    public static <T> T run(String name, Supplier<T> action) {
        for (int attempt = 1; ; attempt++) {
            try {
                return action.get();
            } catch (PessimisticLockingFailureException ex) {
                if (attempt == MAX_ATTEMPTS || !isDeadlock(ex)) {
                    throw ex;
                }
                log.warn("{} deadlocked; retrying. attempt={}", name, attempt);
                pause(attempt);
            }
        }
    }

    /** 함께 교착한 요청들이 다시 같은 때에 부딪히지 않도록 조금씩 다르게 쉽니다. */
    private static void pause(int attempt) {
        try {
            Thread.sleep(ThreadLocalRandom.current().nextLong(20L * attempt, 60L * attempt));
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    /** 잠금 시간 초과(10초)까지 되풀이하면 요청이 너무 길어지므로 교착만 다시 합니다. */
    private static boolean isDeadlock(PessimisticLockingFailureException ex) {
        return ex.getMostSpecificCause() instanceof SQLException sql && sql.getErrorCode() == MYSQL_DEADLOCK;
    }
}
