package com.masil.payment.domain;

/** 결제 상태입니다. DB와 API에 이름 그대로 저장하고 내보냅니다. */
public enum PaymentStatus {
    /** 주문만 만들었고 아직 결제하지 않았습니다. */
    READY,
    /** 토스에 승인을 요청했고 결과를 아직 확정하지 못했습니다. */
    CONFIRMING,
    PAID,
    /** 모임이 끝나 가이드에게 정산했습니다. 낸 사람에게는 결제 완료와 같습니다. */
    SETTLED,
    /** 승인되지 않아 돈이 나가지 않았습니다. 다시 결제하려면 새 주문을 만듭니다. */
    FAILED,
    /** 환불하기로 정했고 토스 취소가 끝나지 않았습니다. 실패하면 자동으로 다시 시도합니다. */
    REFUNDING,
    REFUNDED
}
