package com.masil.content.domain;

/** 관광지가 회원이 담거나 좋아한 곳과 얼마나 비슷한지입니다. */
public enum TasteLevel {
    /** 자주 담거나 좋아한 특징이 있는 곳 */
    GOOD,
    /** 일부만 비슷하거나 지역만 같은 곳 */
    SIMILAR,
    DIFFERENT,
    /** 회원의 기록이나 관광지 정보가 적어 판단할 수 없는 곳 */
    UNKNOWN
}
