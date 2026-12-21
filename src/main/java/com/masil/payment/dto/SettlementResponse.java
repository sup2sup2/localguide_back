package com.masil.payment.dto;

import java.time.LocalDateTime;

import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 가이드가 모집 글 하나로 받는 정산입니다. status는 SCHEDULED(예정), COMPLETED(완료)입니다.
 * settlementAmount는 참가비 합계(totalAmount)에서 마실 수수료(platformFee)를 뺀 금액입니다.
 * 모집 글이 지워졌으면 recruitId가 null이고 title은 남습니다.
 */
@Getter
@NoArgsConstructor
public class SettlementResponse {
    private String recruitId;
    private String title;
    private int paymentCount;
    private long totalAmount;
    private long platformFee;
    private long settlementAmount;
    private String status;
    private LocalDateTime settleDueAt;
    private LocalDateTime settledAt;
}
