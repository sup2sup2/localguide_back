package com.masil.payment.service;

import java.time.LocalDateTime;
import java.time.ZoneId;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import com.masil.global.exception.BusinessException;
import com.masil.payment.client.TossPayment;
import com.masil.payment.client.TossPaymentsClient;
import com.masil.payment.client.TossRejectedException;
import com.masil.payment.dao.PaymentDao;
import com.masil.payment.domain.PaymentStatus;
import com.masil.payment.dto.PaymentRow;

import lombok.extern.slf4j.Slf4j;

/**
 * REFUNDING인 결제를 토스에서 취소합니다. 모집 취소처럼 여러 건을 돌려줄 때 요청이 오래 걸리지 않도록 전용 스레드에서 합니다.
 * 실패하면 REFUNDING으로 남고 {@link PaymentRecoveryScheduler}가 다시 부릅니다.
 */
@Slf4j
@Component
class PaymentRefundWorker {
    private static final ZoneId KOREA = ZoneId.of("Asia/Seoul");

    private final PaymentDao payments;
    private final TossPaymentsClient toss;
    private final TaskExecutor executor;

    PaymentRefundWorker(PaymentDao payments, TossPaymentsClient toss,
                        @Qualifier(PaymentSchedulingConfig.SCHEDULER) TaskExecutor executor) {
        this.payments = payments;
        this.toss = toss;
        this.executor = executor;
    }

    @TransactionalEventListener
    public void onCommitted(RefundEvent event) {
        event.getPaymentIds().forEach(paymentId -> executor.execute(() -> refund(paymentId)));
    }

    /** 이미 환불한 결제면 아무것도 하지 않습니다. 예외는 밖으로 던지지 않습니다. */
    void refund(long paymentId) {
        try {
            PaymentRow payment = payments.findById(paymentId)
                    .filter(row -> row.getStatus() == PaymentStatus.REFUNDING).orElse(null);
            if (payment == null) {
                return;
            }
            TossPayment canceled = cancel(payment);
            if (canceled == null || !canceled.isCanceled()) {
                log.error("Refund of payment {} is not finished; it will be retried", paymentId);
                return;
            }
            payments.markRefunded(paymentId, canceled.getCanceledAt() == null ? LocalDateTime.now(KOREA)
                    : canceled.getCanceledAt());
        } catch (BusinessException ex) {
            log.warn("Refund of payment {} is postponed: {}", paymentId, ex.getErrorCode());
        } catch (RuntimeException ex) {
            log.error("Refund of payment {} failed", paymentId, ex);
        }
    }

    /** 토스가 거절하면 이미 취소된 결제인지 조회합니다. 취소는 됐는데 응답만 받지 못했을 수 있습니다. */
    private TossPayment cancel(PaymentRow payment) {
        try {
            return toss.cancel(payment.getPaymentKey(), payment.getCancelReason());
        } catch (TossRejectedException ex) {
            try {
                return toss.findByOrderId(payment.getOrderId()).orElse(null);
            } catch (TossRejectedException ignored) {
                return null;
            }
        }
    }
}
