package com.masil.content.service;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.masil.content.client.TourApiClient;
import com.masil.content.dao.ContentDao;
import com.masil.content.dto.ContentItem;
import com.masil.content.dto.ContentPageResponse;
import com.masil.content.dto.ContentSearchCondition;
import com.masil.content.dto.RegionResponse;
import com.masil.content.dto.TourDetail;
import com.masil.content.dto.TourDetailResponse;

@Service
public class ContentService {
    private static final Logger LOG = LoggerFactory.getLogger(ContentService.class);

    private final ContentDao contents;
    private final TourApiClient tourApi;

    public ContentService(ContentDao contents, TourApiClient tourApi) {
        this.contents = contents;
        this.tourApi = tourApi;
    }

    @Transactional(readOnly = true)
    public ContentPageResponse list(ContentSearchCondition query) {
        int pageSize = ContentSearchCondition.PAGE_SIZE;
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
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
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
            LOG.warn("Tour overview cache failed for {} ({})", id, ex.getClass().getSimpleName());
        }
    }
}
