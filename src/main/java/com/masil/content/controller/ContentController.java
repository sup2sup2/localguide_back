package com.masil.content.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.masil.content.dto.ContentPageResponse;
import com.masil.content.dto.ContentSearchCondition;
import com.masil.content.service.ContentService;
import com.masil.global.web.ApiResponse;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/v1/contents")
@RequiredArgsConstructor
public class ContentController {
    private final ContentService contentService;

    @GetMapping
    public ApiResponse<ContentPageResponse> getContents(@RequestParam(defaultValue = "ALL") String source,
                                                        @RequestParam(required = false) String sidoCode,
                                                        @RequestParam(required = false) String sigunguCode,
                                                        @RequestParam(required = false) Integer contentTypeId,
                                                        @RequestParam(required = false) String keyword,
                                                        @RequestParam(defaultValue = "latest") String sort,
                                                        @RequestParam(defaultValue = "1") int page,
                                                        @RequestParam(required = false) Integer size) {
        var condition = ContentSearchCondition.of(source, sidoCode, sigunguCode, contentTypeId, keyword, sort,
                page, size);
        return ApiResponse.ok(contentService.getContents(condition));
    }
}
