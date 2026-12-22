package com.masil.payment.service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.masil.guide.dao.GuideApplicationDao;
import com.masil.guide.dao.GuideRecruitDao;
import com.masil.guide.dto.GuideApplicationRow;
import com.masil.guide.dto.GuideRecruitRow;
import com.masil.payment.client.TossPayment;
import com.masil.payment.dao.PaymentDao;
import com.masil.payment.domain.PaymentStatus;
import com.masil.payment.dto.PaymentRow;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 결제 상태를 바꾸는 트랜잭션입니다. 토스를 부르는 동안 DB 행을 잠그지 않도록 {@link PaymentService}와 나눴습니다.
 * <p>
 * 모두 모집 글 → 결제 순서로 잠급니다. 승인·신청 취소·모집 취소도 모집 글을 먼저 잠그므로 서로 차례로 처리됩니다.
 * 잠글 모집 글을 알아내려고 결제나 신청을 먼저 읽으므로 READ COMMITTED로 실행합니다. REPEATABLE READ에서는 잠금을 기다리는 사이
 * 커밋된 취소가 보이지 않습니다(GuideApplicationService.approve와 같은 이유).
 */
@Slf4j
@Service
@RequiredArgsConstructor
class PaymentWriter {
    private static final String APPROVED = "APPROVED";
    private static final String CANCELED = "CANCELED";
    /** 토스 orderName의 최대 길이입니다. 모집 제목은 150자까지입니다. */
    static final int MAX_ORDER_NAME_LENGTH = 100;
    static final String NOT_PAYABLE_REASON = "결제하는 동안 신청이나 모집이 취소됨";

    private final PaymentDao payments;
    private final GuideRecruitDao recruits;
    private final GuideApplicationDao applications;
    private final PaymentRefundService refunds;
    private final SettlementService settlements;

    /**
     * 승인된 내 신청의 주문을 만듭니다. 아직 결제하지 않은 주문이 있으면 그대로 다시 씁니다.
     * 결제창을 두 개 열어도 주문이 하나라서 두 번 결제되지 않습니다.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PaymentRow openOrder(long userId, long applicationId) {
        LocalDateTime now = LocalDateTime.now();
        long recruitId = applications.findById(applicationId).filter(row -> row.getUserId() == userId)
                .orElseThrow(PaymentWriter::notFound).getRecruitId();
        GuideRecruitRow recruit = recruits.findRecruitForUpdate(recruitId, now)
                .orElseThrow(PaymentWriter::notFound);
        requirePayable(recruit, applicationId, now);
        PaymentRow active = payments.findActiveByApplicationForUpdate(applicationId).orElse(null);
        if (active != null) {
            if (active.getStatus() == PaymentStatus.PAID || active.getStatus() == PaymentStatus.SETTLED) {
                throw new BusinessException(ErrorCode.ALREADY_PAID);
            }
            if (active.getStatus() == PaymentStatus.CONFIRMING) {
                throw new BusinessException(ErrorCode.PAYMENT_IN_PROGRESS);
            }
            if (active.getAmount() == recruit.getFeeAmount()) {
                return active;
            }
            // 취소했다가 다시 승인받는 사이 참가비가 바뀌었습니다.
            payments.markFailed(active.getPaymentId());
        }
        String orderId = "masil-" + UUID.randomUUID();
        payments.insertOrder(orderId, userId, recruitId, applicationId, recruit.getUserId(),
                orderName(recruit.getTitle()), recruit.getFeeAmount());
        return find(orderId);
    }

    /**
     * 토스에 승인을 요청하기 직전에 금액과 신청 상태를 다시 확인하고 CONFIRMING으로 바꿉니다.
     * 이미 처리한 결제면 바꾸지 않고 그대로 돌려줍니다. 결과 화면을 새로 고쳐도 오류가 나지 않게 하려는 것입니다.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PaymentRow begin(long userId, String orderId, String paymentKey, int amount) {
        LocalDateTime now = LocalDateTime.now();
        PaymentRow found = payments.findByOrderId(orderId)
                .filter(row -> row.getUserId() != null && row.getUserId() == userId)
                .orElseThrow(PaymentWriter::notFound);
        GuideRecruitRow recruit = lockRecruit(found, now);
        PaymentRow payment = payments.findByOrderIdForUpdate(orderId).orElseThrow(PaymentWriter::notFound);
        if (payment.getAmount() != amount) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST);
        }
        if (payment.getStatus() == PaymentStatus.FAILED) {
            throw new BusinessException(ErrorCode.PAYMENT_REJECTED);
        }
        if (payment.getStatus() != PaymentStatus.READY) {
            return payment;
        }
        if (recruit == null || payment.getApplicationId() == null) {
            throw notFound();
        }
        requirePayable(recruit, payment.getApplicationId(), now);
        if (payment.getAmount() != recruit.getFeeAmount()) {
            // 주문을 만든 뒤 취소했다가 다시 승인받는 사이 참가비가 바뀌었습니다. 새 주문을 만들어야 합니다.
            throw new BusinessException(ErrorCode.PAYMENT_NOT_ALLOWED);
        }
        payments.markConfirming(payment.getPaymentId(), paymentKey);
        return find(orderId);
    }

    /**
     * 토스의 결과를 적습니다. result가 null이면 토스에 승인된 결제가 없다는 뜻입니다.
     * 승인되는 사이 신청이나 모집이 취소됐으면 PAID로 두지 않고 바로 환불합니다.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PaymentRow complete(String orderId, TossPayment result) {
        PaymentRow found = payments.findByOrderId(orderId).orElseThrow(PaymentWriter::notFound);
        GuideRecruitRow recruit = lockRecruit(found, LocalDateTime.now());
        PaymentRow payment = payments.findByOrderIdForUpdate(orderId).orElseThrow(PaymentWriter::notFound);
        boolean confirming = payment.getStatus() == PaymentStatus.CONFIRMING;
        // FAILED로 적은 뒤에 승인된 것이 확인되면 돈을 돌려줘야 하므로 FAILED도 처리합니다.
        if (!confirming && payment.getStatus() != PaymentStatus.FAILED) {
            return payment;
        }
        if (result == null || !result.isApproved()) {
            if (confirming) {
                payments.markFailed(payment.getPaymentId());
            }
            return find(orderId);
        }
        boolean payable = confirming && result.isDone() && result.getTotalAmount() == payment.getAmount()
                && isJoined(recruit, payment);
        if (!payable) {
            log.warn("Payment {} was approved but cannot be kept; refunding", payment.getPaymentId());
        }
        payments.markApproved(payment.getPaymentId(), payable ? PaymentStatus.PAID : PaymentStatus.REFUNDING,
                result.getPaymentKey(), result.getMethod(), result.getReceiptUrl(), result.getApprovedAt(),
                payable ? null : NOT_PAYABLE_REASON);
        if (payable) {
            settlements.schedule(payment.getPaymentId(), payment.getAmount(), recruit.getMeetingAt());
        } else {
            refunds.refundAfterCommit(List.of(payment.getPaymentId()));
        }
        return find(orderId);
    }

    /** 취소하지 않은, 모임 전인 모집의 승인된 신청이고 참가비가 있어야 합니다. 숨긴 글은 신청할 때처럼 404입니다. */
    private void requirePayable(GuideRecruitRow recruit, long applicationId, LocalDateTime now) {
        if (recruit.isHidden()) {
            throw notFound();
        }
        if (CANCELED.equals(recruit.getStatus()) || !recruit.getMeetingAt().isAfter(now)) {
            throw new BusinessException(ErrorCode.RECRUIT_NOT_OPEN);
        }
        if (recruit.getFeeAmount() <= 0 || !isApproved(applicationId)) {
            throw new BusinessException(ErrorCode.PAYMENT_NOT_ALLOWED);
        }
    }

    private boolean isJoined(GuideRecruitRow recruit, PaymentRow payment) {
        return recruit != null && !CANCELED.equals(recruit.getStatus()) && payment.getApplicationId() != null
                && isApproved(payment.getApplicationId());
    }

    /** 모집 글을 잠근 뒤에 부릅니다. 잠금을 기다리는 사이 취소됐을 수 있어 최신 상태를 다시 읽습니다. */
    private boolean isApproved(long applicationId) {
        return applications.findLatestById(applicationId).map(GuideApplicationRow::getStatus)
                .filter(APPROVED::equals).isPresent();
    }

    /** 모집 글이 지워졌으면 null입니다. */
    private GuideRecruitRow lockRecruit(PaymentRow payment, LocalDateTime now) {
        return payment.getRecruitId() == null ? null
                : recruits.findRecruitForUpdate(payment.getRecruitId(), now).orElse(null);
    }

    private PaymentRow find(String orderId) {
        return payments.findByOrderId(orderId).orElseThrow(PaymentWriter::notFound);
    }

    /** 이모지처럼 두 글자로 저장되는 문자의 가운데는 자르지 않습니다. */
    static String orderName(String title) {
        if (title.length() <= MAX_ORDER_NAME_LENGTH) {
            return title;
        }
        int end = MAX_ORDER_NAME_LENGTH - 1;
        return title.substring(0, Character.isHighSurrogate(title.charAt(end - 1)) ? end - 1 : end) + "…";
    }

    private static BusinessException notFound() {
        return new BusinessException(ErrorCode.NOT_FOUND);
    }
}
