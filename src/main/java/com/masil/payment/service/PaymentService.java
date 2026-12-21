package com.masil.payment.service;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.masil.payment.client.TossPayment;
import com.masil.payment.client.TossPaymentsClient;
import com.masil.payment.client.TossRejectedException;
import com.masil.payment.dao.PaymentDao;
import com.masil.payment.domain.PaymentStatus;
import com.masil.payment.dto.PaymentConfirmRequest;
import com.masil.payment.dto.PaymentOrderRequest;
import com.masil.payment.dto.PaymentOrderResponse;
import com.masil.payment.dto.PaymentResponse;
import com.masil.payment.dto.PaymentRow;

import lombok.RequiredArgsConstructor;

/**
 * 가이드 모집 참가비 결제(F602)입니다. 가이드가 신청을 승인하면 신청자가 토스페이먼츠로 결제합니다.
 * 주문 만들기 → (브라우저) 토스 결제창 → 승인 순서이고, 돈은 승인할 때 나갑니다.
 * 환불은 {@link PaymentRefundService}가 맡습니다.
 */
@Service
@RequiredArgsConstructor
public class PaymentService {
    private static final int MAX_PAYMENT_KEY_LENGTH = 200;
    private static final int MAX_ORDER_ID_LENGTH = 64;

    private final PaymentWriter writer;
    private final PaymentDao payments;
    private final TossPaymentsClient toss;

    /** 금액은 요청에서 받지 않고 모집 글의 참가비로 정합니다. */
    public PaymentOrderResponse openOrder(long userId, PaymentOrderRequest request) {
        if (request == null || request.getApplicationId() == null) {
            throw invalid();
        }
        if (!toss.isConfigured()) {
            throw new BusinessException(ErrorCode.PAYMENT_UNAVAILABLE);
        }
        PaymentRow order = writer.openOrder(userId, request.getApplicationId());
        return new PaymentOrderResponse(order.getOrderId(), order.getOrderName(), order.getAmount(),
                toss.getClientKey());
    }

    /**
     * 토스에 승인을 요청하고 결과를 적습니다. 토스를 부르는 동안에는 트랜잭션이 없습니다.
     * 응답을 받지 못하면 CONFIRMING으로 남고 503입니다. 같은 요청을 다시 보내면 이어서 확인하고,
     * 다시 보내지 않아도 {@link PaymentRecoveryScheduler}가 나중에 확정합니다.
     */
    public PaymentResponse confirm(long userId, PaymentConfirmRequest request) {
        if (request == null || request.getAmount() == null || !isText(request.getPaymentKey(), MAX_PAYMENT_KEY_LENGTH)
                || !isText(request.getOrderId(), MAX_ORDER_ID_LENGTH)) {
            throw invalid();
        }
        PaymentRow payment = writer.begin(userId, request.getOrderId(), request.getPaymentKey(), request.getAmount());
        if (payment.getStatus() == PaymentStatus.CONFIRMING) {
            payment = writer.complete(payment.getOrderId(), approve(payment));
        }
        if (payment.getStatus() == PaymentStatus.FAILED) {
            throw new BusinessException(ErrorCode.PAYMENT_REJECTED);
        }
        return PaymentResponse.from(payment);
    }

    @Transactional(readOnly = true)
    public List<PaymentResponse> findMine(long userId) {
        return payments.findMine(userId).stream().map(PaymentResponse::from).toList();
    }

    /**
     * 토스가 거절해도 바로 실패로 보지 않고 우리 주문번호로 다시 조회합니다. 앞선 요청이 이미 승인됐는데
     * 응답만 받지 못했으면 "이미 처리된 결제"로 거절되기 때문입니다. 승인된 결제가 없으면 null입니다.
     */
    private TossPayment approve(PaymentRow payment) {
        try {
            return toss.confirm(payment.getPaymentKey(), payment.getOrderId(), payment.getAmount());
        } catch (TossRejectedException ex) {
            if (ex.isProcessing()) {
                throw new BusinessException(ErrorCode.PAYMENT_IN_PROGRESS);
            }
            return lookUp(payment.getOrderId());
        }
    }

    private TossPayment lookUp(String orderId) {
        try {
            return toss.findByOrderId(orderId).orElse(null);
        } catch (TossRejectedException ex) {
            // 조회가 거절되면 결과를 알 수 없습니다. 실패로 적지 않습니다.
            throw new BusinessException(ErrorCode.PAYMENT_UNAVAILABLE);
        }
    }

    private static boolean isText(String value, int max) {
        return value != null && !value.isBlank() && value.length() <= max;
    }

    private static BusinessException invalid() {
        return new BusinessException(ErrorCode.INVALID_REQUEST);
    }
}
