package com.masil.chat.support;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * 대화 요약은 외부 AI의 크레딧을 쓰므로 회원과 서버 전체의 하루 횟수, 동시 실행 수를 제한합니다.
 * 서버 메모리에만 세므로 서버를 다시 켜면 처음부터 셉니다. 서버 한 대를 기준으로 합니다.
 */
public class ChatSummaryLimit {
    private final int dailyPerUser;
    private final int dailyTotal;
    private final int maxRunning;
    private final Supplier<LocalDate> today;
    private final Map<Long, Integer> used = new HashMap<>();
    private final Set<Long> running = new HashSet<>();
    private int total;
    private LocalDate day;

    public ChatSummaryLimit(int dailyPerUser, int dailyTotal, int maxRunning, Supplier<LocalDate> today) {
        this.dailyPerUser = dailyPerUser;
        this.dailyTotal = dailyTotal;
        this.maxRunning = maxRunning;
        this.today = today;
    }

    /**
     * AI에 보내기 직전에 부릅니다. true면 횟수에 넣었으므로 보내고, 반드시 {@link #finish}를 부릅니다.
     * 답을 받지 못해도 비용이 들 수 있어 실패한 요청의 횟수도 돌려주지 않습니다.
     */
    public synchronized boolean tryStart(long userId) {
        LocalDate now = today.get();
        if (!now.equals(day)) {
            day = now;
            used.clear();
            total = 0;
        }
        if (running.size() >= maxRunning || running.contains(userId)
                || used.getOrDefault(userId, 0) >= dailyPerUser || total >= dailyTotal) {
            return false;
        }
        running.add(userId);
        used.merge(userId, 1, Integer::sum);
        total++;
        return true;
    }

    public synchronized void finish(long userId) {
        running.remove(userId);
    }
}
