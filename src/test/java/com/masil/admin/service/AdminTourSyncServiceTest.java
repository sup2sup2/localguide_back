package com.masil.admin.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.masil.admin.dao.AdminDao;
import com.masil.admin.dto.AdminPageRequest;
import com.masil.admin.dto.TourSyncLogResponse;
import com.masil.admin.dto.TourSyncRunResponse;
import com.masil.content.dto.TourSyncResult;
import com.masil.content.service.TourSyncService;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;

class AdminTourSyncServiceTest {
    private AdminDao admin;
    private TourSyncService tourSync;
    private AdminTourSyncService service;

    @BeforeEach
    void setUp() {
        admin = mock(AdminDao.class);
        tourSync = mock(TourSyncService.class);
        service = new AdminTourSyncService(admin, tourSync);
    }

    @Test
    void runIsManualAndReturnsCounts() {
        when(tourSync.sync(TourSyncService.MANUAL)).thenReturn(Optional.of(new TourSyncResult(3, 2, 1, 4)));
        TourSyncRunResponse result = service.run(1L);
        assertThat(result.getInsertedCount()).isEqualTo(3);
        assertThat(result.getUpdatedCount()).isEqualTo(2);
        assertThat(result.getHiddenCount()).isEqualTo(1);
        assertThat(result.getSkippedCount()).isEqualTo(4);
    }

    @Test
    void runThatCannotStartIsConflict() {
        // 키 미설정·최초 적재 전·실행 중이면 TourSyncService가 빈 값을 돌려줍니다.
        when(tourSync.sync(TourSyncService.MANUAL)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.run(1L)).isInstanceOfSatisfying(BusinessException.class,
                ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.TOUR_SYNC_UNAVAILABLE));
    }

    @Test
    void failureDuringSyncIsRethrown() {
        when(tourSync.sync(TourSyncService.MANUAL)).thenThrow(new IllegalStateException("TourAPI failed"));
        assertThatThrownBy(() -> service.run(1L)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void logsArePaged() {
        AdminPageRequest page = AdminPageRequest.of(1, 12);
        when(admin.findTourSyncLogs(page)).thenReturn(List.of(new TourSyncLogResponse()));
        when(admin.countTourSyncLogs()).thenReturn(13L);
        var result = service.getLogs(page);
        assertThat(result.getContent()).hasSize(1);
        assertThat(result.getTotalElements()).isEqualTo(13);
        assertThat(result.getTotalPages()).isEqualTo(2);
    }
}
