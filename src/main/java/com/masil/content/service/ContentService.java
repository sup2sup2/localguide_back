package com.masil.content.service;

import java.util.List;

import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.masil.content.client.TourApiClient;
import com.masil.content.dao.ContentDao;
import com.masil.content.dto.ContentItem;
import com.masil.content.dto.ContentPageResponse;
import com.masil.content.dto.ContentSearchCondition;
import com.masil.content.dto.RegionResponse;
import com.masil.content.dto.TourDetail;
import com.masil.content.dto.TourDetailResponse;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
@RequiredArgsConstructor
public class ContentService {
    private final ContentDao contents;
    private final TourApiClient tourApi;

    @Transactional(readOnly = true)
    public ContentPageResponse list(ContentSearchCondition query) {
        int pageSize = query.size();
        String keyword = query.keyword() == null ? null : "%" + query.keyword()
                .replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
        List<ContentItem> items = contents.findVisible(query.source(), query.sort(), query.region(),
                query.district(), query.type(), keyword, pageSize, (query.page() - 1L) * pageSize);
        long total = contents.countVisible(query.source(), query.region(), query.district(), query.type(), keyword);
        return new ContentPageResponse(items, query.page(), pageSize, total, Math.ceilDiv(total, pageSize));
    }

    public List<RegionResponse> regions() {
        return contents.regions();
    }

    public TourDetailResponse detail(long id) {
        TourDetail place = contents.tourDetail(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.PLACE_NOT_FOUND));
        if (place.overview() != null) {
            return new TourDetailResponse(place, place.overview(), false);
        }
        return tourApi.overview(id).map(overview -> {
            cacheOverview(id, overview);
            return new TourDetailResponse(place, overview, false);
        }).orElseGet(() -> new TourDetailResponse(place, null, true));
    }

    private void cacheOverview(long id, String overview) {
        try {
            contents.cacheTourOverview(id, overview);
        } catch (DataAccessException ex) {
            log.warn("Tour overview cache failed for {} ({})", id, ex.getClass().getSimpleName());
        }
    }
}
