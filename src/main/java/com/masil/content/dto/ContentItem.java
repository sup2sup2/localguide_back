package com.masil.content.dto;

public record ContentItem(long contentId, String source, String title, String regionName, String districtName,
                          String address, int contentType, String imageUrl, Integer likeCount) {}
