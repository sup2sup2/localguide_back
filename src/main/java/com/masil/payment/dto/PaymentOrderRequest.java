package com.masil.payment.dto;

import lombok.Getter;
import lombok.NoArgsConstructor;

/** 결제할 내 참여 신청입니다. 금액은 받지 않고 서버가 모집 글의 참가비로 정합니다. */
@Getter
@NoArgsConstructor
public class PaymentOrderRequest {
    private Long applicationId;
}
