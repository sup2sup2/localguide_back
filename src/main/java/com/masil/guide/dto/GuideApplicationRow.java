package com.masil.guide.dto;

import java.time.LocalDateTime;

import com.masil.payment.domain.PaymentStatus;

import lombok.Getter;
import lombok.NoArgsConstructor;

/** guide_applications 한 행과 신청한 회원의 닉네임, 가장 최근 결제 상태(주문한 적 없으면 null)입니다. */
@Getter
@NoArgsConstructor
public class GuideApplicationRow {
    private long applicationId;
    private long recruitId;
    private long userId;
    private String nickname;
    private String message;
    private String status;
    private PaymentStatus paymentStatus;
    private LocalDateTime createdAt;
}
