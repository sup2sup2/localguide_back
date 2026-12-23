package com.masil.payment.dto;

import java.time.LocalDateTime;

import com.masil.payment.domain.PaymentStatus;

import lombok.Getter;
import lombok.NoArgsConstructor;

/** payments 한 행입니다. 회원·모집 글·신청이 지워지면 그 ID는 null입니다. */
@Getter
@NoArgsConstructor
public class PaymentRow {
    private long paymentId;
    private String orderId;
    private Long userId;
    private Long recruitId;
    private Long applicationId;
    private String orderName;
    private int amount;
    private PaymentStatus status;
    private String paymentKey;
    private String method;
    private String receiptUrl;
    private String cancelReason;
    private LocalDateTime approvedAt;
    private LocalDateTime refundedAt;
    private LocalDateTime createdAt;
    /** 상태가 마지막으로 바뀐 시각입니다. REFUNDING이면 환불을 시작한 시각입니다. */
    private LocalDateTime updatedAt;
}
