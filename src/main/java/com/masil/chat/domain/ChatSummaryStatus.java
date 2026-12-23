package com.masil.chat.domain;

/** 지금 대화 요약을 새로 만들 수 있는지입니다. 만들 수 없으면 그 이유입니다. */
public enum ChatSummaryStatus {
    AVAILABLE,
    /** 오늘 내 횟수를 다 썼습니다. */
    USER_LIMIT,
    /** 오늘 서버 전체의 횟수를 다 썼습니다. */
    SERVER_LIMIT,
    /** 내 요약을 이미 만들고 있거나, 서버가 동시에 만들 수 있는 만큼 만들고 있습니다. */
    BUSY
}
