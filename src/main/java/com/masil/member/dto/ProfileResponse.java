package com.masil.member.dto;

public record ProfileResponse(String memberId, String nickname, String provider, String localVerificationStatus) {}
