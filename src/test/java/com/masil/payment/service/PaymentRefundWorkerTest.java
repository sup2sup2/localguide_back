package com.masil.payment.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.util.ReflectionTestUtils;

import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.masil.payment.client.TossPayment;
import com.masil.payment.client.TossPaymentsClient;
import com.masil.payment.client.TossRejectedException;
import com.masil.payment.client.TossUnavailableException;
import com.masil.payment.dao.PaymentDao;
import com.masil.payment.domain.PaymentStatus;
import com.masil.payment.dto.PaymentRow;

/** 끝나지 않은 환불을 로그 한 줄로 찾을 수 있는지 봅니다. */
@ExtendWith(OutputCaptureExtension.class)
class PaymentRefundWorkerTest {
    private final PaymentDao payments = mock(PaymentDao.class);
    private final TossPaymentsClient toss = mock(TossPaymentsClient.class);
    private final PaymentRefundWorker worker = new PaymentRefundWorker(payments, toss, Runnable::run);

    @BeforeEach
    void setUp() {
        PaymentRow row = new PaymentRow();
        ReflectionTestUtils.setField(row, "paymentId", 77L);
        ReflectionTestUtils.setField(row, "orderId", "secret-order");
        ReflectionTestUtils.setField(row, "paymentKey", "secret-key");
        ReflectionTestUtils.setField(row, "cancelReason", "참여 신청 취소");
        ReflectionTestUtils.setField(row, "status", PaymentStatus.REFUNDING);
        ReflectionTestUtils.setField(row, "updatedAt", LocalDateTime.of(2026, 12, 1, 9, 30, 15));
        when(payments.findById(77)).thenReturn(Optional.of(row));
    }

    @Test
    void refusedRefundLogsThePaymentTheCodeAndSinceWhen(CapturedOutput output) {
        when(toss.cancel("secret-key", "참여 신청 취소")).thenThrow(new TossRejectedException(403, "REFUND_REJECTED"));
        when(toss.findByOrderId("secret-order")).thenReturn(Optional.of(payment("DONE")));

        worker.refund(77);

        assertLogged(output, "ERROR", "tossCode=REFUND_REJECTED, httpStatus=403, refundingSince=2026-12-01T09:30:15");
        verify(payments, never()).markRefunded(anyLong(), any());
    }

    /** 거절된 뒤의 조회까지 실패해도 처음 거절된 코드를 남깁니다. */
    @Test
    void codeIsKeptWhenTheLookupFailsToo(CapturedOutput output) {
        when(toss.cancel("secret-key", "참여 신청 취소")).thenThrow(new TossRejectedException(403, "REFUND_REJECTED"));
        when(toss.findByOrderId("secret-order")).thenThrow(new BusinessException(ErrorCode.PAYMENT_UNAVAILABLE));

        worker.refund(77);

        assertLogged(output, "WARN", "tossCode=REFUND_REJECTED, httpStatus=403, refundingSince=2026-12-01T09:30:15");
    }

    @Test
    void unavailableTossIsLoggedWithoutACode(CapturedOutput output) {
        when(toss.cancel("secret-key", "참여 신청 취소")).thenThrow(new BusinessException(ErrorCode.PAYMENT_UNAVAILABLE));

        worker.refund(77);

        assertLogged(output, "WARN", "tossCode=null, httpStatus=null, refundingSince=2026-12-01T09:30:15");
        verify(toss, never()).findByOrderId(any());
    }

    /** 5xx, 401, 429도 결제 번호가 있는 같은 줄에서 토스 코드와 HTTP 상태를 봅니다. */
    @Test
    void errorAnswerOfTossIsLoggedWithTheCodeAndTheStatus(CapturedOutput output) {
        when(toss.cancel("secret-key", "참여 신청 취소")).thenThrow(new TossUnavailableException(429, "TOO_MANY_REQUESTS"));

        worker.refund(77);

        assertLogged(output, "WARN", "tossCode=TOO_MANY_REQUESTS, httpStatus=429, refundingSince=2026-12-01T09:30:15");
        verify(toss, never()).findByOrderId(any());
    }

    @Test
    void refundCanceledEarlierIsFinished() {
        when(toss.cancel("secret-key", "참여 신청 취소"))
                .thenThrow(new TossRejectedException(403, "ALREADY_CANCELED_PAYMENT"));
        when(toss.findByOrderId("secret-order")).thenReturn(Optional.of(payment("CANCELED")));

        worker.refund(77);

        verify(payments).markRefunded(77, LocalDateTime.of(2026, 12, 1, 10, 0));
    }

    private static TossPayment payment(String status) {
        return TossPayment.builder().paymentKey("secret-key").status(status).totalAmount(5000)
                .canceledAt(LocalDateTime.of(2026, 12, 1, 10, 0)).build();
    }

    private static void assertLogged(CapturedOutput output, String level, String detail) {
        assertThat(output.getAll().lines()).filteredOn(line -> line.contains("Refund of payment 77")).singleElement()
                .satisfies(line -> assertThat(line).contains(level, detail));
        assertThat(output.getAll()).doesNotContain("secret-key", "secret-order");
    }
}
