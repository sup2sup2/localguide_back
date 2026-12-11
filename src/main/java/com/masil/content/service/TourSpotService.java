package com.masil.content.service;

import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import com.masil.content.client.TourApiClient;
import com.masil.content.dao.TourSpotDao;
import com.masil.content.dto.TourSpotDetail;
import com.masil.content.dto.TourSpotDetailResponse;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
@RequiredArgsConstructor
public class TourSpotService {
    private final TourSpotDao tourSpotDao;
    private final TourApiClient tourApiClient;

    /** 상세 설명이 아직 없으면 TourAPI에서 가져와 tour_spots.overview에 캐시합니다. 실패해도 상세는 응답합니다. */
    public TourSpotDetailResponse getDetail(long spotId) {
        TourSpotDetail spot = tourSpotDao.findVisibleDetail(spotId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PLACE_NOT_FOUND));
        if (spot.getOverview() != null) {
            return TourSpotDetailResponse.of(spot, spot.getOverview());
        }
        String overview = tourApiClient.overview(spot.getContentId()).orElse(null);
        if (overview != null) {
            cacheOverview(spotId, overview);
        }
        return TourSpotDetailResponse.of(spot, overview);
    }

    private void cacheOverview(long spotId, String overview) {
        try {
            tourSpotDao.updateOverviewIfEmpty(spotId, overview);
        } catch (DataAccessException ex) {
            log.warn("Tour overview cache failed for spot {} ({})", spotId, ex.getClass().getSimpleName());
        }
    }
}
