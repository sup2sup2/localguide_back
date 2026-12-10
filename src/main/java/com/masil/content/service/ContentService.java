package com.masil.content.service;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import com.masil.content.client.TourApiClient;
import com.masil.content.dao.ContentDao;
import com.masil.content.dto.ContentPageResponse;
import com.masil.content.dto.ContentSearchCondition;
import com.masil.content.dto.RegionResponse;
import com.masil.content.dto.TourDetail;
import com.masil.content.dto.TourDetailResponse;

@Service
public class ContentService {
    private final ContentDao contents;
    private final TourApiClient tourApi;

    public ContentService(ContentDao contents, TourApiClient tourApi) {
        this.contents = contents;
        this.tourApi = tourApi;
    }

    public ContentPageResponse list(ContentSearchCondition condition) {
        return contents.findVisible(condition);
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
            contents.cacheTourOverview(id, overview);
            return new TourDetailResponse(place, overview, false);
        }).orElseGet(() -> new TourDetailResponse(place, null, true));
    }
}
