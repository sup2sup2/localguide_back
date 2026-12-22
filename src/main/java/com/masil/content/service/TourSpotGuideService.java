package com.masil.content.service;

import java.time.LocalDate;
import java.time.ZoneId;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import com.masil.content.client.SpotGuideWriter;
import com.masil.content.dao.TourSpotDao;
import com.masil.content.dto.TourSpotDetail;
import com.masil.content.dto.TourSpotDetailResponse;
import com.masil.content.dto.TourSpotGuideResponse;
import com.masil.course.support.AiUsageLimit;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;

import lombok.extern.slf4j.Slf4j;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/** 관광공사 소개글을 AI가 정리한 소개를 돌려줍니다. 관광지마다 한 번만 만들고 tour_spots.ai_guide에 저장합니다. */
@Slf4j
@Service
public class TourSpotGuideService {
    static final int DAILY_LIMIT = 50;
    private static final int MAX_RUNNING = 5;
    /** 한 회원이 여러 관광지를 빠르게 넘겨 볼 때도 함께 만들 수 있는 수입니다. */
    private static final int MAX_RUNNING_PER_USER = 3;
    /** 이보다 짧은 소개글은 정리할 내용이 없어, AI가 없는 말을 채워 넣기 쉽습니다. */
    static final int MIN_OVERVIEW_LENGTH = 50;

    private final TourSpotService tourSpotService;
    private final TourSpotDao tourSpotDao;
    private final SpotGuideWriter writer;
    private final AiUsageLimit limit;
    private final JsonMapper json = JsonMapper.builder().build();

    public TourSpotGuideService(TourSpotService tourSpotService, TourSpotDao tourSpotDao, SpotGuideWriter writer,
                                @Value("${masil.claude.guide-daily-limit:300}") int dailyTotal) {
        this.tourSpotService = tourSpotService;
        this.tourSpotDao = tourSpotDao;
        this.writer = writer;
        limit = new AiUsageLimit(DAILY_LIMIT, dailyTotal, MAX_RUNNING, MAX_RUNNING_PER_USER,
                () -> LocalDate.now(ZoneId.of("Asia/Seoul")));
    }

    public TourSpotGuideResponse getGuide(long userId, long spotId) {
        TourSpotDetail spot = tourSpotDao.findVisibleDetail(spotId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PLACE_NOT_FOUND));
        TourSpotGuideResponse saved = read(spot);
        return saved != null ? saved : write(userId, spotId);
    }

    private TourSpotGuideResponse write(long userId, long spotId) {
        TourSpotDetailResponse spot = tourSpotService.getSpot(spotId);
        String overview = spot.getOverview();
        if (!writer.isConfigured() || overview == null || overview.length() < MIN_OVERVIEW_LENGTH
                || !limit.tryStart(userId)) {
            throw new BusinessException(ErrorCode.PLACE_GUIDE_UNAVAILABLE);
        }
        try {
            TourSpotGuideResponse guide = writer.write(spot.getTitle(), overview, spot.getUsage())
                    .orElseThrow(() -> new BusinessException(ErrorCode.PLACE_GUIDE_UNAVAILABLE));
            save(spotId, overview, guide);
            return guide;
        } finally {
            limit.finish(userId, true);
        }
    }

    private TourSpotGuideResponse read(TourSpotDetail spot) {
        if (spot.getAiGuide() == null) {
            return null;
        }
        try {
            return json.readValue(spot.getAiGuide(), TourSpotGuideResponse.class);
        } catch (JacksonException ex) {
            log.warn("Saved guide of spot {} cannot be read ({})", spot.getSpotId(), ex.getClass().getSimpleName());
            return null;
        }
    }

    private void save(long spotId, String overview, TourSpotGuideResponse guide) {
        try {
            tourSpotDao.updateAiGuide(spotId, overview, json.writeValueAsString(guide));
        } catch (DataAccessException ex) {
            log.warn("Guide save failed for spot {} ({})", spotId, ex.getClass().getSimpleName());
        }
    }
}
