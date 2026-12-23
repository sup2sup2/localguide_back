package com.masil.payment.service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.function.Consumer;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.masil.global.exception.BusinessException;
import com.masil.payment.client.TossPaymentsClient;
import com.masil.payment.client.TossRejectedException;
import com.masil.payment.dao.PaymentDao;
import com.masil.payment.domain.PaymentStatus;
import com.masil.payment.dto.PaymentRow;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 토스 응답을 받지 못했거나 처리 중에 서버가 꺼져 끝나지 않은 결제를 5분마다 마무리합니다.
 * 토스 키가 없으면 아무것도 하지 않습니다.
 * <p>
 * 한 번에 50건씩 보고, 계속 실패하는 결제가 많아도 뒤의 결제가 막히지 않도록 다음 실행은 본 결제 다음부터 이어서 봅니다.
 * 이어 볼 위치는 메모리에만 두므로 서버를 다시 시작하면 처음부터 봅니다.
 */
@Slf4j
@Component
class PaymentRecoveryScheduler {
    /** 방금 바뀐 결제는 처리 중일 수 있으므로 기다립니다. */
    static final int REFUND_RETRY_MINUTES = 2;
    /** 토스는 인증하고 10분이 지나면 승인하지 않으므로, 15분이 지난 결제는 결과가 더 바뀌지 않습니다. */
    static final int CONFIRM_EXPIRY_MINUTES = 15;
    static final int BATCH_SIZE = 50;

    private final PaymentDao payments;
    private final PaymentWriter writer;
    private final PaymentRefundWorker refunds;
    private final TossPaymentsClient toss;
    private final Duration stepLimit;
    private final Lap confirming = new Lap(PaymentStatus.CONFIRMING, CONFIRM_EXPIRY_MINUTES);
    private final Lap refunding = new Lap(PaymentStatus.REFUNDING, REFUND_RETRY_MINUTES);

    /**
     * @param stepLimit 결제 확인과 환불이 한 번에 각각 쓸 수 있는 시간입니다. 토스가 느릴 때 새 환불이 오래 기다리지 않게 합니다.
     *                  부르고 있는 토스 요청은 끊지 않고, 넘으면 남은 결제를 다음 실행으로 미룹니다.
     */
    PaymentRecoveryScheduler(PaymentDao payments, PaymentWriter writer, PaymentRefundWorker refunds,
                             TossPaymentsClient toss,
                             @Value("${masil.toss.recovery-step-limit:PT2M}") Duration stepLimit) {
        this.payments = payments;
        this.writer = writer;
        this.refunds = refunds;
        this.toss = toss;
        this.stepLimit = stepLimit;
    }

    @Scheduled(initialDelay = 60_000, fixedDelay = 300_000, scheduler = PaymentSchedulingConfig.SCHEDULER)
    public void recover() {
        if (!toss.isConfigured()) {
            return;
        }
        recover(confirming, this::settle);
        recover(refunding, payment -> refunds.refund(payment.getPaymentId()));
    }

    private void recover(Lap lap, Consumer<PaymentRow> handler) {
        try {
            long startedAt = System.nanoTime();
            List<PaymentRow> targets = nextTargets(lap);
            for (int i = 0; i < targets.size(); i++) {
                // 시간이 지났는지는 한 건을 처리한 뒤에 봅니다. 아무리 느려도 실행할 때마다 한 건은 나아갑니다.
                if (i > 0 && System.nanoTime() - startedAt >= stepLimit.toNanos()) {
                    log.warn("Recovery of {} payments stopped after {} of {}; the rest will continue in the next run",
                            lap.status, i, targets.size());
                    return;
                }
                lap.after = targets.get(i);
                handler.accept(targets.get(i));
            }
            if (targets.size() < BATCH_SIZE) {
                lap.until = null;
            }
        } catch (RuntimeException ex) {
            log.error("Recovery of {} payments failed", lap.status, ex);
        }
    }

    /** 앞선 실행에서 본 결제의 다음부터 가져옵니다. 남은 것이 없으면 처음부터 다시 봅니다. */
    private List<PaymentRow> nextTargets(Lap lap) {
        if (lap.until != null) {
            List<PaymentRow> rest = payments.findStale(lap.status, lap.until, lap.after, BATCH_SIZE);
            if (!rest.isEmpty()) {
                return rest;
            }
        }
        lap.after = null;
        lap.until = payments.findLastStaleAt(lap.status, lap.minutes).orElse(null);
        return lap.until == null ? List.of() : payments.findStale(lap.status, lap.until, null, BATCH_SIZE);
    }

    /**
     * 토스에 승인된 결제가 있으면 PAID나 환불로, 없으면 FAILED로 확정합니다.
     * 한 건의 오류로 뒤에 있는 다른 회원의 결제와 환불이 멈추지 않도록 예외를 밖으로 던지지 않습니다.
     */
    private void settle(PaymentRow payment) {
        try {
            writer.complete(payment.getOrderId(), toss.findByOrderId(payment.getOrderId()).orElse(null));
        } catch (BusinessException | TossRejectedException ex) {
            log.warn("Payment {} is still unsettled: {}", payment.getPaymentId(), ex.getMessage());
        } catch (RuntimeException ex) {
            log.error("Settling payment {} failed", payment.getPaymentId(), ex);
        }
    }

    /**
     * 한 상태의 결제를 처음부터 끝까지 한 번 보는 동안의 위치입니다.
     * 끝(until)은 시작할 때 정합니다. 보는 사이 새로 실패한 결제가 계속 뒤에 붙어도 한 바퀴가 끝나고 앞의 결제를 다시 시도합니다.
     */
    @RequiredArgsConstructor
    private static final class Lap {
        private final PaymentStatus status;
        private final int minutes;
        /** null이면 다음 실행 때 처음부터 봅니다. */
        private volatile LocalDateTime until;
        /** 마지막으로 시도한 결제입니다. */
        private volatile PaymentRow after;
    }
}
