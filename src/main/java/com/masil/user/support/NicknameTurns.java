package com.masil.user.support;

import java.util.Locale;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import java.util.stream.IntStream;

import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 번호가 겹칠 수 있는 이름으로 함께 가입하는 요청을 한 줄로 세웁니다(서버 한 대 기준). 먼저 온 요청이 커밋해야 다음 요청이 쓰인 번호를 읽습니다.
 * 줄을 세우지 않으면 같은 번호를 함께 넣다가 진 쪽들이 서로의 잠금을 기다려 교착합니다. 서버가 여러 대여도 닉네임이 겹치지는
 * 않지만(UNIQUE) 그 교착은 다시 생길 수 있고, 그때는 SignupService가 가입을 다시 합니다.
 */
public class NicknameTurns {
    /** 이름마다 만들지 않고 나누어 씁니다. 다른 이름이 같은 자리에 걸리면 잠깐 기다릴 뿐입니다. */
    private final ReentrantLock[] locks = IntStream.range(0, 64).mapToObj(i -> new ReentrantLock())
            .toArray(ReentrantLock[]::new);

    /** work를 실행합니다. 트랜잭션 안이면 그 트랜잭션이 끝날 때까지, 아니면 work가 끝날 때까지 차례를 쥡니다. */
    public <T> T run(String name, Supplier<T> work) {
        // DB는 닉네임의 대소문자를 구분하지 않습니다.
        ReentrantLock lock = locks[Math.floorMod(name.toLowerCase(Locale.ROOT).hashCode(), locks.length)];
        lock.lock();
        boolean untilCompletion = false;
        try {
            if (TransactionSynchronizationManager.isSynchronizationActive()) {
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void afterCompletion(int status) {
                        lock.unlock();
                    }
                });
                untilCompletion = true;
            }
            return work.get();
        } finally {
            if (!untilCompletion) {
                lock.unlock();
            }
        }
    }
}
