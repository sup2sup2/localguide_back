package com.masil.content.dto;

public record TourDetail(long contentId, String title, String regionName, String districtName, String address,
                         int contentType, String imageUrl, String overview) {}
