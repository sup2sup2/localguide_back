package com.masil.payment.service;

import java.time.LocalDateTime;
import java.util.List;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.masil.payment.dao.PaymentDao;
import com.masil.payment.dto.SettlementResponse;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 가이드에게 참가비를 정산합니다(모의 정산). 실제 송금은 하지 않고 PAID를 SETTLED로 바꿔 기록만 남깁니다.
 * 환불은 모임 전까지만 하고 정산은 모임이 시작하고 3일 뒤에 하므로, 정산한 돈을 환불하는 일은 없습니다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SettlementService {
    static final int DELAY_DAYS = 3;
    static final int FEE_PERCENT = 10;

    private final PaymentDao payments;

    /** 결제가 승인될 때 수수료(1원 미만은 버림)와 정산 예정일을 정합니다. 참여자가 있으면 모임 일시는 바뀌지 않습니다. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void schedule(long paymentId, int amount, LocalDateTime meetingAt) {
        payments.scheduleSettlement(paymentId, amount * FEE_PERCENT / 100, meetingAt.plusDays(DELAY_DAYS));
    }

    /** 모집 글별로 묶은 내 정산 내역입니다. 환불한 결제는 뺍니다. */
    @Transactional(readOnly = true)
    public List<SettlementResponse> findMine(long guideId) {
        return payments.findSettlements(guideId);
    }

    /**
     * 정산 예정일이 지난 결제를 매시 정각에 정산합니다. 서버가 꺼져 있었으면 다음 실행 때 함께 처리합니다.
     * 여러 행을 한꺼번에 잠그면 회원 탈퇴와 교착될 수 있어 한 건씩 바꿉니다.
     * 환불과 겹쳐도 둘 다 PAID인 행만 바꾸므로 먼저 커밋된 쪽만 적용됩니다.
     */
    @Scheduled(cron = "0 0 * * * *", scheduler = PaymentSchedulingConfig.SETTLEMENT_SCHEDULER)
    public void settleDue() {
        LocalDateTime now = LocalDateTime.now();
        int settled = 0;
        for (long paymentId : payments.findSettlementDueIds(now)) {
            settled += payments.markSettled(paymentId, now);
        }
        if (settled > 0) {
            log.info("Settled {} payments", settled);
        }
    }
}
