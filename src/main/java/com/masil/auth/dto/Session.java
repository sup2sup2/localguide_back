package com.masil.auth.dto;

public record Session(String memberId, String accessToken, String refreshToken) {}
