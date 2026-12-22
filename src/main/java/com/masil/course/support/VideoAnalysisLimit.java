package com.masil.course.support;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * 영상 분석은 한 번에 토큰을 많이 쓰므로 회원마다 하루 횟수와 동시 실행 수를 제한합니다.
 * 서버 메모리에만 세므로 서버를 다시 켜면 처음부터 셉니다. 서버 한 대를 기준으로 합니다.
 */
public class VideoAnalysisLimit {
    private final int dailyPerUser;
    private final int maxRunning;
    private final Supplier<LocalDate> today;
    private final Map<Long, Integer> used = new HashMap<>();
    private final Set<Long> running = new HashSet<>();
    private LocalDate day;

    public VideoAnalysisLimit(int dailyPerUser, int maxRunning, Supplier<LocalDate> today) {
        this.dailyPerUser = dailyPerUser;
        this.maxRunning = maxRunning;
        this.today = today;
    }

    /** 시작해도 되면 true입니다. true를 받았으면 반드시 {@link #finish}를 부릅니다. */
    public synchronized boolean tryStart(long userId) {
        LocalDate now = today.get();
        if (!now.equals(day)) {
            day = now;
            used.clear();
        }
        if (running.size() >= maxRunning || running.contains(userId)
                || used.getOrDefault(userId, 0) >= dailyPerUser) {
            return false;
        }
        running.add(userId);
        return true;
    }

    /** 분석하지 못한 요청은 횟수에 넣지 않습니다. */
    public synchronized void finish(long userId, boolean analyzed) {
        running.remove(userId);
        if (analyzed) {
            used.merge(userId, 1, Integer::sum);
        }
    }
}
