package com.masil.admin.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.masil.admin.dao.AdminDao;
import com.masil.admin.dto.AdminPageRequest;
import com.masil.admin.dto.AdminPageResponse;
import com.masil.admin.dto.TourSyncLogResponse;
import com.masil.admin.dto.TourSyncRunResponse;
import com.masil.content.service.TourSyncService;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/** 관리자 TourAPI 동기화 관리(F901, F1001-B): 실행 이력 조회와 수동 즉시 실행입니다. */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminTourSyncService {
    private final AdminDao admin;
    private final TourSyncService tourSync;

    /** 최초 적재·정기·수동 실행 이력을 시작 시각 최신순으로 돌려줍니다. */
    @Transactional(readOnly = true)
    public AdminPageResponse<TourSyncLogResponse> getLogs(AdminPageRequest page) {
        return AdminPageResponse.of(admin.findTourSyncLogs(page), page, admin.countTourSyncLogs());
    }

    /**
     * 변경분 동기화를 지금 실행하고 끝날 때까지 기다려 결과 건수를 돌려줍니다. 이력은 MANUAL로 남습니다.
     * API 키가 없거나, 최초 적재가 성공하지 않았거나, 다른 동기화가 실행 중이면 409 TOUR_SYNC_UNAVAILABLE입니다.
     * 도중에 실패하면 이력을 FAILED로 남기고 500 INTERNAL_ERROR입니다(TourSyncService가 예외를 다시 던짐).
     * 동기화는 페이지마다 따로 저장하므로 이 메서드는 트랜잭션을 열지 않습니다.
     */
    public TourSyncRunResponse run(long adminId) {
        log.info("Admin started TourAPI sync: adminId={}", adminId);
        return tourSync.sync(TourSyncService.MANUAL).map(TourSyncRunResponse::from)
                .orElseThrow(() -> new BusinessException(ErrorCode.TOUR_SYNC_UNAVAILABLE));
    }
}
