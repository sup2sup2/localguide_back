package com.masil.content.controller;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.masil.content.dto.ContentPageResponse;
import com.masil.content.dto.ContentSearchCondition;
import com.masil.content.dto.RegionResponse;
import com.masil.content.dto.TourDetailResponse;
import com.masil.content.service.ContentService;

@RestController
class ContentController {
    private final ContentService service;

    ContentController(ContentService service) {
        this.service = service;
    }

    @GetMapping("/api/contents")
    ContentPageResponse list(@RequestParam(defaultValue = "1") int page,
                             @RequestParam(defaultValue = "12") int size,
                             @RequestParam(defaultValue = "all") String source,
                             @RequestParam(defaultValue = "latest") String sort,
                             @RequestParam(required = false) String region,
                             @RequestParam(required = false) String district,
                             @RequestParam(required = false) Integer type,
                             @RequestParam(required = false) String keyword) {
        return service.list(new ContentSearchCondition(page, size, source, sort, region, district, type, keyword));
    }

    @GetMapping("/api/regions")
    List<RegionResponse> regions() {
        return service.regions();
    }

    @GetMapping("/api/places/{id}")
    TourDetailResponse detail(@PathVariable long id) {
        return service.detail(id);
    }
}
