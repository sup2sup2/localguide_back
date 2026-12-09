package com.masil.contents;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
class ContentController {
    private final ContentRepository contents;
    private final TourApi tourApi;

    ContentController(ContentRepository contents, TourApi tourApi) {
        this.contents = contents;
        this.tourApi = tourApi;
    }

    @GetMapping("/api/contents")
    ContentRepository.ContentPage list(@RequestParam(defaultValue = "1") int page,
                                       @RequestParam(defaultValue = "12") int size,
                                       @RequestParam(defaultValue = "all") String source,
                                       @RequestParam(defaultValue = "latest") String sort,
                                       @RequestParam(required = false) String region,
                                       @RequestParam(required = false) String district,
                                       @RequestParam(required = false) Integer type,
                                       @RequestParam(required = false) String keyword) {
        return contents.findVisible(new ContentQuery(page, size, source, sort, region, district, type, keyword));
    }

    @GetMapping("/api/regions")
    List<ContentRepository.Region> regions() {
        return contents.regions();
    }

    @GetMapping("/api/places/{id}")
    TourDetailResponse detail(@PathVariable long id) {
        ContentRepository.TourDetail place = contents.tourDetail(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (place.overview() != null) {
            return new TourDetailResponse(place, place.overview(), false);
        }
        return tourApi.overview(id).map(overview -> {
            contents.cacheTourOverview(id, overview);
            return new TourDetailResponse(place, overview, false);
        }).orElseGet(() -> new TourDetailResponse(place, null, true));
    }

    record TourDetailResponse(ContentRepository.TourDetail place, String overview, boolean overviewUnavailable) {}
}
