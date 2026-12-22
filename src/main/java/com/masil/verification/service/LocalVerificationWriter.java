package com.masil.verification.service;

import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.masil.verification.dao.LocalVerificationDao;
import com.masil.verification.domain.LocalVerification;
import com.masil.verification.dto.LocalVerificationRow;

import lombok.RequiredArgsConstructor;

/**
 * 현지인 인증 저장·삭제만 트랜잭션으로 묶습니다. {@link LocalVerificationService}만 씁니다.
 * <p>
 * TMAP 호출(최대 약 8초) 동안 DB 연결을 잡지 않으려고 저장을 별도 빈으로 나눴습니다.
 * 같은 클래스 안에서 부르면 Spring 프록시를 거치지 않아 {@code @Transactional}이 적용되지 않으므로,
 * 다른 빈에서 이 빈을 주입받아 불러야 합니다.
 */
@Service
@RequiredArgsConstructor
class LocalVerificationWriter {
    private final LocalVerificationDao dao;

    /** 인증을 넣거나 바꾸고, 응답에 쓸 상태(지역 이름 포함)를 같은 트랜잭션에서 다시 읽습니다. */
    @Transactional
    public Optional<LocalVerificationRow> save(LocalVerification verification) {
        dao.upsert(verification);
        return dao.findStatusByUserId(verification.getUserId());
    }

    /** 회원의 인증을 지우고 지운 행 수를 돌려줍니다. */
    @Transactional
    public int delete(long userId) {
        return dao.deleteByUserId(userId);
    }
}
