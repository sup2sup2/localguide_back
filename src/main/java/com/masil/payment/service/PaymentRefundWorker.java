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
import com.masil.payment.client.TossUnavailableException;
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
            if (payment != null) {
                refund(payment);
            }
        } catch (RuntimeException ex) {
            log.error("Refund of payment {} failed", paymentId, ex);
        }
    }

    /**
     * 끝내지 못하면 오래 걸리는 환불을 로그에서 찾을 수 있도록 결제 번호, 토스 코드와 HTTP 상태, 환불을 시작한 시각을
     * 한 줄에 남깁니다. 토스가 답하지 않았으면 코드와 상태는 null입니다.
     */
    private void refund(PaymentRow payment) {
        String code = null;
        Integer httpStatus = null;
        try {
            TossPayment canceled;
            try {
                canceled = toss.cancel(payment.getPaymentKey(), payment.getCancelReason());
            } catch (TossRejectedException ex) {
                code = ex.getCode();
                httpStatus = ex.getHttpStatus();
                canceled = findCanceled(payment);
            }
            if (canceled == null || !canceled.isCanceled()) {
                log.error("Refund of payment {} is not finished; it will be retried. tossCode={}, httpStatus={}, "
                        + "refundingSince={}", payment.getPaymentId(), code, httpStatus, payment.getUpdatedAt());
                return;
            }
            payments.markRefunded(payment.getPaymentId(), canceled.getCanceledAt() == null ? LocalDateTime.now(KOREA)
                    : canceled.getCanceledAt());
        } catch (BusinessException ex) {
            // 거절된 뒤의 조회까지 실패했으면 처음 거절된 이유를 남깁니다.
            if (code == null && ex instanceof TossUnavailableException unavailable) {
                code = unavailable.getCode();
                httpStatus = unavailable.getHttpStatus();
            }
            log.warn("Refund of payment {} is postponed: {}. tossCode={}, httpStatus={}, refundingSince={}",
                    payment.getPaymentId(), ex.getErrorCode(), code, httpStatus, payment.getUpdatedAt());
        }
    }

    /** 토스가 취소를 거절하면 이미 취소된 결제인지 조회합니다. 취소는 됐는데 응답만 받지 못했을 수 있습니다. */
    private TossPayment findCanceled(PaymentRow payment) {
        try {
            return toss.findByOrderId(payment.getOrderId()).orElse(null);
        } catch (TossRejectedException ignored) {
            return null;
        }
    }
}
