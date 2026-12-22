package com.masil.payment.service;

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
 */
@Slf4j
@Component
@RequiredArgsConstructor
class PaymentRecoveryScheduler {
    /** 방금 바뀐 결제는 처리 중일 수 있으므로 기다립니다. */
    static final int REFUND_RETRY_MINUTES = 2;
    /** 토스는 인증하고 10분이 지나면 승인하지 않으므로, 15분이 지난 결제는 결과가 더 바뀌지 않습니다. */
    static final int CONFIRM_EXPIRY_MINUTES = 15;
    private static final int BATCH_SIZE = 50;

    private final PaymentDao payments;
    private final PaymentWriter writer;
    private final PaymentRefundWorker refunds;
    private final TossPaymentsClient toss;

    @Scheduled(initialDelay = 60_000, fixedDelay = 300_000, scheduler = PaymentSchedulingConfig.SCHEDULER)
    public void recover() {
        if (!toss.isConfigured()) {
            return;
        }
        try {
            payments.findStale(PaymentStatus.CONFIRMING, CONFIRM_EXPIRY_MINUTES, BATCH_SIZE).forEach(this::settle);
            payments.findStale(PaymentStatus.REFUNDING, REFUND_RETRY_MINUTES, BATCH_SIZE)
                    .forEach(payment -> refunds.refund(payment.getPaymentId()));
        } catch (RuntimeException ex) {
            log.error("Payment recovery failed", ex);
        }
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
}
