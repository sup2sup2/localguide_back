package com.masil.payment.dto;

import java.time.LocalDateTime;

import com.masil.payment.domain.PaymentStatus;

import lombok.Builder;
import lombok.Getter;

/** 결제 한 건입니다. 모집 글이 지워졌으면 recruitId가 null이고 orderName은 남습니다. */
@Getter
@Builder
public class PaymentResponse {
    private final String paymentId;
    private final String orderId;
    private final String recruitId;
    private final String orderName;
    private final int amount;
    private final PaymentStatus status;
    private final String method;
    private final String receiptUrl;
    private final String cancelReason;
    private final LocalDateTime approvedAt;
    private final LocalDateTime refundedAt;
    private final LocalDateTime createdAt;

    public static PaymentResponse from(PaymentRow row) {
        return PaymentResponse.builder()
                .paymentId(Long.toString(row.getPaymentId()))
                .orderId(row.getOrderId())
                .recruitId(row.getRecruitId() == null ? null : Long.toString(row.getRecruitId()))
                .orderName(row.getOrderName())
                .amount(row.getAmount())
                .status(row.getStatus())
                .method(row.getMethod())
                .receiptUrl(row.getReceiptUrl())
                .cancelReason(row.getCancelReason())
                .approvedAt(row.getApprovedAt())
                .refundedAt(row.getRefundedAt())
                .createdAt(row.getCreatedAt())
                .build();
    }
}
