package com.masil.payment.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.LongStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.test.util.ReflectionTestUtils;

import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.masil.payment.client.TossPaymentsClient;
import com.masil.payment.dao.PaymentDao;
import com.masil.payment.domain.PaymentStatus;
import com.masil.payment.dto.PaymentRow;

/** 모든 결제가 계속 실패할 때 무엇을 어떤 순서로 다시 시도하는지 봅니다. 결제 번호가 클수록 늦게 바뀐 결제입니다. */
class PaymentRecoverySchedulerTest {
    private static final LocalDateTime BASE = LocalDateTime.of(2026, 12, 1, 0, 0);
    private static final Duration ENOUGH = Duration.ofHours(1);

    private final PaymentDao payments = mock(PaymentDao.class);
    private final PaymentWriter writer = mock(PaymentWriter.class);
    private final PaymentRefundWorker refunds = mock(PaymentRefundWorker.class);
    private final TossPaymentsClient toss = mock(TossPaymentsClient.class);
    private final List<PaymentRow> confirming = new ArrayList<>();
    private final List<PaymentRow> refunding = new ArrayList<>();
    private final List<Long> confirmed = new ArrayList<>();
    private final List<Long> refunded = new ArrayList<>();

    @BeforeEach
    void setUp() {
        when(toss.isConfigured()).thenReturn(true);
        stub(PaymentStatus.CONFIRMING, PaymentRecoveryScheduler.CONFIRM_EXPIRY_MINUTES, confirming);
        stub(PaymentStatus.REFUNDING, PaymentRecoveryScheduler.REFUND_RETRY_MINUTES, refunding);
        when(toss.findByOrderId(anyString())).thenAnswer(call -> {
            confirmed.add(Long.valueOf(call.getArgument(0)));
            throw new BusinessException(ErrorCode.PAYMENT_UNAVAILABLE);
        });
        doAnswer(call -> refunded.add(call.getArgument(0))).when(refunds).refund(anyLong());
    }

    @Test
    void continuesAfterTheLastPageAndThenStartsOver() {
        add(confirming, 1, 60);
        add(refunding, 1, 120);
        PaymentRecoveryScheduler scheduler = scheduler(ENOUGH);

        assertThat(run(scheduler, confirmed)).isEqualTo(ids(1, 50));
        assertThat(refunded).isEqualTo(ids(1, 50));
        assertThat(run(scheduler, refunded)).isEqualTo(ids(51, 100));
        assertThat(confirmed).isEqualTo(ids(51, 60));
        assertThat(run(scheduler, refunded)).isEqualTo(ids(101, 120));
        assertThat(confirmed).isEqualTo(ids(1, 50));
        assertThat(run(scheduler, refunded)).isEqualTo(ids(1, 50));
    }

    /** 50건으로 딱 떨어지면 다음 실행이 헛돌지 않고 바로 처음부터 봅니다. */
    @Test
    void startsOverAtOnceWhenNothingIsLeft() {
        add(refunding, 1, 50);
        PaymentRecoveryScheduler scheduler = scheduler(ENOUGH);

        assertThat(run(scheduler, refunded)).isEqualTo(ids(1, 50));
        assertThat(run(scheduler, refunded)).isEqualTo(ids(1, 50));
    }

    /** 실행할 때마다 새 실패가 50건씩 붙어도 한 바퀴가 끝나 앞의 결제를 다시 시도합니다. */
    @Test
    void newFailuresDoNotKeepTheOldOnesWaitingForever() {
        add(refunding, 1, 60);
        PaymentRecoveryScheduler scheduler = scheduler(ENOUGH);

        assertThat(run(scheduler, refunded)).isEqualTo(ids(1, 50));
        add(refunding, 61, 110);
        assertThat(run(scheduler, refunded)).isEqualTo(ids(51, 60));
        add(refunding, 111, 160);
        assertThat(run(scheduler, refunded)).isEqualTo(ids(1, 50));
    }

    @Test
    void stopsAfterTheTimeLimitAndContinuesFromTheLastTriedPayment() {
        add(confirming, 1, 3);
        add(refunding, 1, 3);
        PaymentRecoveryScheduler scheduler = scheduler(Duration.ZERO);

        // 결제 확인이 시간을 다 써도 환불은 따로 한 건씩 나아갑니다.
        for (List<Long> expected : List.of(ids(1, 1), ids(2, 2), ids(3, 3), ids(1, 1))) {
            assertThat(run(scheduler, refunded)).isEqualTo(expected);
            assertThat(confirmed).isEqualTo(expected);
        }
    }

    @Test
    void theLimitIsTheTotalTimeOfAStep() {
        add(refunding, 1, 10);
        doAnswer(call -> {
            refunded.add(call.getArgument(0));
            Thread.sleep(60);
            return null;
        }).when(refunds).refund(anyLong());

        // 두 건(120ms 이상)이면 100ms를 넘으므로 세 번째는 시작하지 않습니다.
        assertThat(run(scheduler(Duration.ofMillis(100)), refunded)).hasSizeBetween(1, 2);
    }

    @Test
    void failureOfOneStepDoesNotStopTheOther() {
        add(refunding, 1, 1);
        when(payments.findLastStaleAt(eq(PaymentStatus.CONFIRMING), anyInt()))
                .thenThrow(new IllegalStateException("db down"));

        assertThat(run(scheduler(ENOUGH), refunded)).isEqualTo(ids(1, 1));
    }

    @Test
    void settlementHasItsOwnThread() throws Exception {
        assertThat(PaymentRecoveryScheduler.class.getMethod("recover").getAnnotation(Scheduled.class).scheduler())
                .isEqualTo(PaymentSchedulingConfig.SCHEDULER);
        assertThat(SettlementService.class.getMethod("settleDue").getAnnotation(Scheduled.class).scheduler())
                .isEqualTo(PaymentSchedulingConfig.SETTLEMENT_SCHEDULER);
    }

    private List<Long> run(PaymentRecoveryScheduler scheduler, List<Long> tried) {
        confirmed.clear();
        refunded.clear();
        scheduler.recover();
        return tried;
    }

    private PaymentRecoveryScheduler scheduler(Duration stepLimit) {
        return new PaymentRecoveryScheduler(payments, writer, refunds, toss, stepLimit);
    }

    /** 매퍼의 SQL과 같은 순서와 조건으로 답합니다. SQL 자체는 PaymentApiTest가 실제 DB로 봅니다. */
    private void stub(PaymentStatus status, int minutes, List<PaymentRow> rows) {
        when(payments.findLastStaleAt(status, minutes)).thenAnswer(call -> rows.stream().map(PaymentRow::getUpdatedAt)
                .max(Comparator.naturalOrder()));
        when(payments.findStale(eq(status), any(), any(), anyInt())).thenAnswer(call -> {
            LocalDateTime until = call.getArgument(1);
            PaymentRow after = call.getArgument(2);
            return rows.stream().filter(row -> !row.getUpdatedAt().isAfter(until))
                    .filter(row -> after == null || row.getPaymentId() > after.getPaymentId())
                    .limit(call.<Integer>getArgument(3)).toList();
        });
    }

    private static void add(List<PaymentRow> rows, long from, long to) {
        LongStream.rangeClosed(from, to).forEach(id -> {
            PaymentRow row = new PaymentRow();
            ReflectionTestUtils.setField(row, "paymentId", id);
            ReflectionTestUtils.setField(row, "orderId", Long.toString(id));
            ReflectionTestUtils.setField(row, "updatedAt", BASE.plusSeconds(id));
            rows.add(row);
        });
    }

    private static List<Long> ids(long from, long to) {
        return LongStream.rangeClosed(from, to).boxed().toList();
    }
}
