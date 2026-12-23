package com.masil.course.support;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

/**
 * AI 요청은 팀이 함께 쓰는 크레딧을 쓰므로 회원과 서버 전체의 하루 횟수, 동시 실행 수를 제한합니다.
 * 서버 메모리에만 세므로 서버를 다시 켜면 처음부터 셉니다. 서버 한 대를 기준으로 합니다.
 * 회원은 회원 번호가 아니라 {@link com.masil.user.support.UsageLimitKeys}의 키로 구분합니다. 재가입해도 이어서 셉니다.
 */
public class AiUsageLimit {
    private final int dailyPerUser;
    private final int dailyTotal;
    private final int maxRunning;
    private final int maxRunningPerUser;
    private final Supplier<LocalDate> today;
    private final Map<String, Integer> used = new HashMap<>();
    private final Map<String, Integer> running = new HashMap<>();
    private int runningTotal;
    private int total;
    private LocalDate day;

    public AiUsageLimit(int dailyPerUser, int dailyTotal, int maxRunning, int maxRunningPerUser,
                        Supplier<LocalDate> today) {
        this.dailyPerUser = dailyPerUser;
        this.dailyTotal = dailyTotal;
        this.maxRunning = maxRunning;
        this.maxRunningPerUser = maxRunningPerUser;
        this.today = today;
    }

    /** 시작해도 되면 true입니다. true를 받았으면 반드시 {@link #finish}를 부릅니다. */
    public synchronized boolean tryStart(String memberKey) {
        LocalDate now = today.get();
        if (!now.equals(day)) {
            day = now;
            used.clear();
            total = 0;
        }
        // 진행 중인 요청도 곧 횟수가 되므로 함께 셉니다.
        int mine = running.getOrDefault(memberKey, 0);
        if (runningTotal >= maxRunning || mine >= maxRunningPerUser
                || used.getOrDefault(memberKey, 0) + mine >= dailyPerUser || total + runningTotal >= dailyTotal) {
            return false;
        }
        running.merge(memberKey, 1, Integer::sum);
        runningTotal++;
        return true;
    }

    /** AI에 보낸 요청은 답을 받지 못해도 비용이 들 수 있으므로 실패해도 셉니다. 보내기 전에 끝났으면 세지 않습니다. */
    public synchronized void finish(String memberKey, boolean sent) {
        running.computeIfPresent(memberKey, (id, count) -> count > 1 ? count - 1 : null);
        runningTotal--;
        if (sent) {
            used.merge(memberKey, 1, Integer::sum);
            total++;
        }
    }
}
