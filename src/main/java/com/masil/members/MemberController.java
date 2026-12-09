package com.masil.members;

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

@RestController
@RequestMapping("/api/members/me")
class MemberController {
    private final MemberService service;
    private final MemberStore members;

    MemberController(MemberService service, MemberStore members) {
        this.service = service;
        this.members = members;
    }

    @GetMapping
    Profile profile(@AuthenticationPrincipal Jwt jwt) {
        return toProfile(members.find(id(jwt))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED)));
    }

    @GetMapping("/recommendations")
    List<MemberStore.MemberPost> recommendations(@AuthenticationPrincipal Jwt jwt) {
        return members.posts(id(jwt));
    }

    @PatchMapping("/nickname")
    Profile nickname(@AuthenticationPrincipal Jwt jwt, @RequestBody Nickname request) {
        return toProfile(service.changeNickname(id(jwt), request.nickname()));
    }

    @GetMapping("/withdrawal-preview")
    WithdrawalPreview withdrawalPreview(@AuthenticationPrincipal Jwt jwt) {
        long id = id(jwt);
        var counts = members.withdrawalCounts(id);
        return new WithdrawalPreview(Long.toString(id), counts.recommendations(), 0, 0, 0, 0, 0,
                counts.refreshTokens(), 0, false);
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void withdraw(@AuthenticationPrincipal Jwt jwt, HttpServletResponse response) {
        service.withdraw(id(jwt));
        AuthController.clearRefreshCookie(response);
    }

    private static long id(Jwt jwt) {
        return Long.parseLong(jwt.getSubject());
    }

    private static Profile toProfile(MemberStore.Member member) {
        return new Profile(Long.toString(member.id()), member.nickname(), member.provider(), "UNVERIFIED");
    }

    record Nickname(String nickname) {}
    record Profile(String memberId, String nickname, String provider, String localVerificationStatus) {}
    record WithdrawalPreview(String memberId, long recommendations, long guidePosts, long applications, long courses,
                             long comments, long likes, long refreshTokens, long localVerifications,
                             boolean hasActiveGuidePosts) {}
}
