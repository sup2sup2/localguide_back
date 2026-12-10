package com.masil.member.dto;

public record WithdrawalPreviewResponse(String memberId, long recommendations, long guidePosts, long applications,
                                        long courses, long comments, long likes, long refreshTokens,
                                        long localVerifications, boolean hasActiveGuidePosts) {}
