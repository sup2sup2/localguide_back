package com.masil.chat.support;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

import com.masil.chat.domain.ChatSummaryStatus;
import com.masil.chat.dto.ChatSummaryUsageResponse;

/**
 * 대화 요약은 외부 AI의 크레딧을 쓰므로 회원과 서버 전체의 하루 횟수, 동시 실행 수를 제한합니다.
 * 서버 메모리에만 세므로 서버를 다시 켜면 처음부터 셉니다. 서버 한 대를 기준으로 합니다.
 * 회원은 회원 번호가 아니라 {@link com.masil.user.support.UsageLimitKeys}의 키로 구분합니다. 재가입해도 이어서 셉니다.
 */
public class ChatSummaryLimit {
    private final int dailyPerUser;
    private final int dailyTotal;
    private final int maxRunning;
    private final Supplier<LocalDate> today;
    private final Map<String, Integer> used = new HashMap<>();
    private final Set<String> running = new HashSet<>();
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
    public synchronized boolean tryStart(String memberKey) {
        startNewDayIfChanged();
        if (status(memberKey) != ChatSummaryStatus.AVAILABLE) {
            return false;
        }
        running.add(memberKey);
        used.merge(memberKey, 1, Integer::sum);
        total++;
        return true;
    }

    public synchronized void finish(String memberKey) {
        running.remove(memberKey);
    }

    /** 오늘 남은 횟수와 지금 새로 만들 수 있는지를 봅니다. 횟수를 줄이지 않습니다. */
    public synchronized ChatSummaryUsageResponse usage(String memberKey) {
        startNewDayIfChanged();
        return new ChatSummaryUsageResponse(dailyPerUser, dailyPerUser - usedToday(memberKey), status(memberKey));
    }

    private void startNewDayIfChanged() {
        LocalDate now = today.get();
        if (!now.equals(day)) {
            day = now;
            used.clear();
            total = 0;
        }
    }

    /** 내 요약을 만드는 중이면 마지막 횟수를 쓴 것이어도 BUSY입니다. 끝나면 그 요약을 볼 수 있습니다. */
    private ChatSummaryStatus status(String memberKey) {
        if (running.contains(memberKey)) {
            return ChatSummaryStatus.BUSY;
        }
        if (usedToday(memberKey) >= dailyPerUser) {
            return ChatSummaryStatus.USER_LIMIT;
        }
        if (total >= dailyTotal) {
            return ChatSummaryStatus.SERVER_LIMIT;
        }
        return running.size() >= maxRunning ? ChatSummaryStatus.BUSY : ChatSummaryStatus.AVAILABLE;
    }

    private int usedToday(String memberKey) {
        return used.getOrDefault(memberKey, 0);
    }
}
