package com.masil.member.controller;

import java.util.List;

import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.masil.auth.support.RefreshTokenCookie;
import com.masil.member.dao.MemberDao;
import com.masil.member.domain.Member;
import com.masil.member.dto.MemberPostResponse;
import com.masil.member.dto.NicknameRequest;
import com.masil.member.dto.ProfileResponse;
import com.masil.member.dto.WithdrawalPreviewResponse;
import com.masil.member.service.MemberService;

@RestController
@RequestMapping("/api/members/me")
class MemberController {
    private final MemberService service;
    private final MemberDao members;
    private final RefreshTokenCookie refreshCookie;

    MemberController(MemberService service, MemberDao members, RefreshTokenCookie refreshCookie) {
        this.service = service;
        this.members = members;
        this.refreshCookie = refreshCookie;
    }

    @GetMapping
    ProfileResponse profile(@AuthenticationPrincipal Jwt jwt) {
        return toProfile(members.find(id(jwt))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED)));
    }

    @GetMapping("/recommendations")
    List<MemberPostResponse> recommendations(@AuthenticationPrincipal Jwt jwt) {
        return members.posts(id(jwt));
    }

    @PatchMapping("/nickname")
    ProfileResponse nickname(@AuthenticationPrincipal Jwt jwt, @RequestBody NicknameRequest request) {
        return toProfile(service.changeNickname(id(jwt), request.nickname()));
    }

    @GetMapping("/withdrawal-preview")
    WithdrawalPreviewResponse withdrawalPreview(@AuthenticationPrincipal Jwt jwt) {
        long id = id(jwt);
        var counts = members.withdrawalCounts(id);
        return new WithdrawalPreviewResponse(Long.toString(id), counts.recommendations(), 0, 0, 0, 0, 0,
                counts.refreshTokens(), 0, false);
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void withdraw(@AuthenticationPrincipal Jwt jwt, HttpServletResponse response) {
        service.withdraw(id(jwt));
        refreshCookie.clear(response);
    }

    private static long id(Jwt jwt) {
        return Long.parseLong(jwt.getSubject());
    }

    private static ProfileResponse toProfile(Member member) {
        return new ProfileResponse(Long.toString(member.id()), member.nickname(), member.provider(), "UNVERIFIED");
    }
}
