package com.masil.payment.dao;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.masil.payment.domain.PaymentStatus;
import com.masil.payment.dto.PaymentRow;
import com.masil.payment.dto.SettlementResponse;

@Mapper
public interface PaymentDao {
    void insertOrder(@Param("orderId") String orderId, @Param("userId") long userId,
                     @Param("recruitId") long recruitId, @Param("applicationId") long applicationId,
                     @Param("guideId") long guideId, @Param("orderName") String orderName,
                     @Param("amount") int amount);

    Optional<PaymentRow> findById(@Param("paymentId") long paymentId);

    Optional<PaymentRow> findByOrderId(@Param("orderId") String orderId);

    Optional<PaymentRow> findByOrderIdForUpdate(@Param("orderId") String orderId);

    /** 끝난 결제(FAILED·SETTLED·REFUNDING·REFUNDED)를 뺀 가장 최근 결제입니다. */
    Optional<PaymentRow> findActiveByApplicationForUpdate(@Param("applicationId") long applicationId);

    List<PaymentRow> findMine(@Param("userId") long userId);

    void markConfirming(@Param("paymentId") long paymentId, @Param("paymentKey") String paymentKey);

    void markFailed(@Param("paymentId") long paymentId);

    /** 토스가 승인한 결제를 적습니다. status는 PAID이거나, 받을 수 없는 결제면 REFUNDING입니다. */
    void markApproved(@Param("paymentId") long paymentId, @Param("status") PaymentStatus status,
                      @Param("paymentKey") String paymentKey, @Param("method") String method,
                      @Param("receiptUrl") String receiptUrl, @Param("approvedAt") LocalDateTime approvedAt,
                      @Param("cancelReason") String cancelReason);

    List<Long> findPaidIdsByApplicationForUpdate(@Param("applicationId") long applicationId);

    List<Long> findPaidIdsByRecruitForUpdate(@Param("recruitId") long recruitId);

    /** 회원의 결제를 상태와 관계없이 모두 잠급니다. */
    List<Long> lockByUser(@Param("userId") long userId);

    /** 모임이 아직 시작하지 않은 모집에 낸 결제입니다. */
    List<Long> findUpcomingPaidIdsByUserForUpdate(@Param("userId") long userId, @Param("now") LocalDateTime now);

    void markRefunding(@Param("paymentIds") List<Long> paymentIds, @Param("reason") String reason);

    /** REFUNDING일 때만 바꿉니다. */
    void markRefunded(@Param("paymentId") long paymentId, @Param("refundedAt") LocalDateTime refundedAt);

    /** 마지막으로 바뀐 지 minutes분이 넘은 결제 가운데 가장 늦게 바뀐 것의 updated_at입니다. 그런 결제가 없으면 비어 있습니다. */
    Optional<LocalDateTime> findLastStaleAt(@Param("status") PaymentStatus status, @Param("minutes") int minutes);

    /** until까지 바뀐 결제를 오래된 것부터 limit건 가져옵니다. after가 있으면 그 결제의 다음부터입니다. */
    List<PaymentRow> findStale(@Param("status") PaymentStatus status, @Param("until") LocalDateTime until,
                               @Param("after") PaymentRow after, @Param("limit") int limit);

    void scheduleSettlement(@Param("paymentId") long paymentId, @Param("platformFee") int platformFee,
                            @Param("settleDueAt") LocalDateTime settleDueAt);

    List<Long> findSettlementDueIds(@Param("now") LocalDateTime now);

    /** 아직 PAID일 때만 바꿉니다. 바꾼 행 수를 돌려줍니다. */
    int markSettled(@Param("paymentId") long paymentId, @Param("now") LocalDateTime now);

    List<SettlementResponse> findSettlements(@Param("guideId") long guideId);
}
