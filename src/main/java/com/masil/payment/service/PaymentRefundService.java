package com.masil.payment.service;

import java.time.LocalDateTime;
import java.util.List;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.masil.payment.dao.PaymentDao;

import lombok.RequiredArgsConstructor;

/**
 * 신청 취소·모집 취소·회원 탈퇴로 돌려줘야 할 결제를 REFUNDING으로 바꿉니다. 참가비는 언제나 전액 돌려줍니다.
 * 부르는 쪽 트랜잭션에 함께 커밋되므로, 취소는 됐는데 환불이 빠지는 일이 없습니다. 토스 취소는 커밋된 뒤
 * {@link PaymentRefundWorker}가 합니다. 모집 글 → 결제 순서로 잠그도록 모집 글을 잠근 뒤에 부릅니다.
 * <p>
 * 승인을 기다리는(CONFIRMING) 결제는 건드리지 않습니다. 승인 결과를 적을 때 신청 상태를 다시 보고 환불합니다.
 */
@Service
@RequiredArgsConstructor
public class PaymentRefundService {
    static final String APPLICATION_CANCELED = "참여 신청 취소";
    static final String RECRUIT_CANCELED = "가이드의 모집 취소";
    static final String GUIDE_WITHDRAWN = "가이드의 탈퇴";
    static final String RECRUIT_DELETED = "관리자의 모집 글 삭제";
    static final String WITHDRAWN = "회원 탈퇴";

    private final PaymentDao payments;
    private final ApplicationEventPublisher events;

    /** 신청자가 모임 전에 신청을 취소했습니다. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void refundApplication(long applicationId) {
        request(payments.findPaidIdsByApplicationForUpdate(applicationId), APPLICATION_CANCELED);
    }

    /** 가이드가 모집을 취소했습니다. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void refundCanceledRecruit(long recruitId) {
        request(payments.findPaidIdsByRecruitForUpdate(recruitId), RECRUIT_CANCELED);
    }

    /** 가이드가 탈퇴해 모집 글이 지워집니다. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void refundRecruitOfWithdrawnGuide(long recruitId) {
        request(payments.findPaidIdsByRecruitForUpdate(recruitId), GUIDE_WITHDRAWN);
    }

    /** 관리자가 모집 글을 지웁니다(F901). 글을 지우기 전에 부릅니다. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void refundRecruit(long recruitId) {
        request(payments.findPaidIdsByRecruitForUpdate(recruitId), RECRUIT_DELETED);
    }

    /**
     * 신청자가 탈퇴합니다. 아직 시작하지 않은 모임의 참가비만 돌려줍니다.
     * 먼저 회원의 결제를 모두 잠가, 승인을 기다리던 결제가 탈퇴 도중에 PAID로 바뀌어 환불에서 빠지지 않게 합니다.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void refundWithdrawal(long userId, LocalDateTime now) {
        payments.lockByUser(userId);
        request(payments.findUpcomingPaidIdsByUserForUpdate(userId, now), WITHDRAWN);
    }

    /** 이미 REFUNDING으로 적은 결제의 토스 취소를 커밋된 뒤에 요청합니다. */
    public void refundAfterCommit(List<Long> paymentIds) {
        events.publishEvent(new RefundEvent(paymentIds));
    }

    private void request(List<Long> paymentIds, String reason) {
        if (paymentIds.isEmpty()) {
            return;
        }
        payments.markRefunding(paymentIds, reason);
        refundAfterCommit(paymentIds);
    }
}
