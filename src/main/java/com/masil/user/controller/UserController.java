package com.masil.user.controller;

import java.util.List;

import jakarta.servlet.http.HttpServletResponse;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.masil.auth.support.RefreshTokenCookie;
import com.masil.course.dto.MyCourseResponse;
import com.masil.course.service.CourseService;
import com.masil.global.web.ApiResponse;
import com.masil.guide.dto.GuideRecruitItem;
import com.masil.guide.dto.MyGuideApplicationResponse;
import com.masil.guide.service.GuideApplicationService;
import com.masil.guide.service.GuideRecruitService;
import com.masil.payment.dto.PaymentResponse;
import com.masil.payment.dto.SettlementResponse;
import com.masil.payment.service.PaymentService;
import com.masil.payment.service.SettlementService;
import com.masil.user.dto.MyPostResponse;
import com.masil.user.dto.NicknameCheckResponse;
import com.masil.user.dto.NicknameRequest;
import com.masil.user.dto.UserResponse;
import com.masil.user.dto.WithdrawalPreviewResponse;
import com.masil.user.service.UserService;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/v1/users")
@RequiredArgsConstructor
public class UserController {
    private final UserService userService;
    private final CourseService courseService;
    private final GuideRecruitService recruitService;
    private final GuideApplicationService applicationService;
    private final PaymentService paymentService;
    private final SettlementService settlementService;
    private final RefreshTokenCookie refreshCookie;

    @GetMapping("/me")
    public ApiResponse<UserResponse> getMe(@AuthenticationPrincipal Jwt jwt) {
        return ApiResponse.ok(userService.getMe(userId(jwt)));
    }

    @GetMapping("/check-nickname")
    public ApiResponse<NicknameCheckResponse> checkNickname(@AuthenticationPrincipal Jwt jwt,
                                                            @RequestParam String nickname) {
        return ApiResponse.ok(userService.checkNickname(userId(jwt), nickname));
    }

    @PatchMapping("/me/nickname")
    public ApiResponse<UserResponse> changeNickname(@AuthenticationPrincipal Jwt jwt,
                                                    @RequestBody NicknameRequest request) {
        return ApiResponse.ok(userService.changeNickname(userId(jwt), request.getNickname()));
    }

    @GetMapping("/me/posts")
    public ApiResponse<List<MyPostResponse>> getMyPosts(@AuthenticationPrincipal Jwt jwt) {
        return ApiResponse.ok(userService.getMyPosts(userId(jwt)));
    }

    @GetMapping("/me/courses")
    public ApiResponse<List<MyCourseResponse>> getMyCourses(@AuthenticationPrincipal Jwt jwt) {
        return ApiResponse.ok(courseService.findMine(userId(jwt)));
    }

    @GetMapping("/me/recruits")
    public ApiResponse<List<GuideRecruitItem>> getMyRecruits(@AuthenticationPrincipal Jwt jwt) {
        return ApiResponse.ok(recruitService.findMine(userId(jwt)));
    }

    @GetMapping("/me/applications")
    public ApiResponse<List<MyGuideApplicationResponse>> getMyApplications(@AuthenticationPrincipal Jwt jwt) {
        return ApiResponse.ok(applicationService.findMine(userId(jwt)));
    }

    /** 최신순입니다. 결제창만 열었거나 승인되지 않은 주문은 뺍니다. */
    @GetMapping("/me/payments")
    public ApiResponse<List<PaymentResponse>> getMyPayments(@AuthenticationPrincipal Jwt jwt) {
        return ApiResponse.ok(paymentService.findMine(userId(jwt)));
    }

    /** 내 모집 글로 받는 참가비의 정산 내역입니다. 정산 예정일이 늦은 것부터입니다. */
    @GetMapping("/me/settlements")
    public ApiResponse<List<SettlementResponse>> getMySettlements(@AuthenticationPrincipal Jwt jwt) {
        return ApiResponse.ok(settlementService.findMine(userId(jwt)));
    }

    @GetMapping("/me/withdrawal-preview")
    public ApiResponse<WithdrawalPreviewResponse> getWithdrawalPreview(@AuthenticationPrincipal Jwt jwt) {
        return ApiResponse.ok(userService.getWithdrawalPreview(userId(jwt)));
    }

    @DeleteMapping("/me")
    public ApiResponse<Void> withdraw(@AuthenticationPrincipal Jwt jwt, HttpServletResponse response) {
        userService.withdraw(userId(jwt));
        refreshCookie.clear(response);
        return ApiResponse.ok();
    }

    private static long userId(Jwt jwt) {
        return Long.parseLong(jwt.getSubject());
    }
}
