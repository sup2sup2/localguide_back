package com.masil.course.support;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * 영상 분석은 한 번에 토큰을 많이 쓰므로 회원과 서버 전체의 하루 횟수, 동시 실행 수를 제한합니다.
 * 서버 메모리에만 세므로 서버를 다시 켜면 처음부터 셉니다. 서버 한 대를 기준으로 합니다.
 */
public class VideoAnalysisLimit {
    private final int dailyPerUser;
    private final int dailyTotal;
    private final int maxRunning;
    private final Supplier<LocalDate> today;
    private final Map<Long, Integer> used = new HashMap<>();
    private final Set<Long> running = new HashSet<>();
    private int total;
    private LocalDate day;

    public VideoAnalysisLimit(int dailyPerUser, int dailyTotal, int maxRunning, Supplier<LocalDate> today) {
        this.dailyPerUser = dailyPerUser;
        this.dailyTotal = dailyTotal;
        this.maxRunning = maxRunning;
        this.today = today;
    }

    /** 시작해도 되면 true입니다. true를 받았으면 반드시 {@link #finish}를 부릅니다. */
    public synchronized boolean tryStart(long userId) {
        LocalDate now = today.get();
        if (!now.equals(day)) {
            day = now;
            used.clear();
            total = 0;
        }
        // 진행 중인 분석도 곧 횟수가 되므로 함께 셉니다.
        if (running.size() >= maxRunning || running.contains(userId)
                || used.getOrDefault(userId, 0) >= dailyPerUser || total + running.size() >= dailyTotal) {
            return false;
        }
        running.add(userId);
        return true;
    }

    /** AI에 보낸 요청은 답을 받지 못해도 비용이 들 수 있으므로 실패해도 셉니다. 보내기 전에 끝났으면 세지 않습니다. */
    public synchronized void finish(long userId, boolean sent) {
        running.remove(userId);
        if (sent) {
            used.merge(userId, 1, Integer::sum);
            total++;
        }
    }
}
