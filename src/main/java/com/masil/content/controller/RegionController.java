package com.masil.content.controller;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.masil.content.dto.SidoResponse;
import com.masil.content.dto.SigunguResponse;
import com.masil.content.service.RegionService;
import com.masil.global.web.ApiResponse;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/v1/regions")
@RequiredArgsConstructor
public class RegionController {
    private final RegionService regionService;

    @GetMapping("/sido")
    public ApiResponse<List<SidoResponse>> getSidos() {
        return ApiResponse.ok(regionService.getSidos());
    }

    @GetMapping("/sigungu")
    public ApiResponse<List<SigunguResponse>> getSigungus(@RequestParam String sidoCode) {
        return ApiResponse.ok(regionService.getSigungus(sidoCode));
    }
}
