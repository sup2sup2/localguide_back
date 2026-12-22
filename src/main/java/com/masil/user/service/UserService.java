package com.masil.user.service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.masil.chat.service.ChatWithdrawalService;
import com.masil.file.domain.FileDomainType;
import com.masil.file.service.FileService;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.masil.guide.service.GuideRecruitService;
import com.masil.localpost.service.LikeService;
import com.masil.user.dao.UserDao;
import com.masil.user.domain.User;
import com.masil.user.dto.MyPostResponse;
import com.masil.user.dto.NicknameCheckResponse;
import com.masil.user.dto.UserResponse;
import com.masil.user.dto.WithdrawalPreviewResponse;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class UserService {
    /** 한글은 완성된 글자와 낱자(ㅋ, ㅠ)만 받습니다. IsHangul에는 보이지 않는 글자(U+3164)와 겉모습이 같은 조합용 자모도 들어 있습니다. */
    private static final String NICKNAME_CHARACTERS = "가-힣ㄱ-ㅎㅏ-ㅣA-Za-z0-9";
    private static final Pattern NICKNAME = Pattern.compile("[" + NICKNAME_CHARACTERS + "]{2,12}");
    private static final Pattern NON_NICKNAME = Pattern.compile("[^" + NICKNAME_CHARACTERS + "]");
    private static final String DEFAULT_NICKNAME = "마실회원";
    private static final int MAX_NICKNAME_LENGTH = 12;
    private static final int MAX_PROVIDER_USER_ID_LENGTH = 100;
    private final UserDao users;
    private final FileService files;
    private final LikeService likes;
    private final ChatWithdrawalService chats;
    private final GuideRecruitService recruits;

    /** 소셜 계정으로 가입한 회원을 찾습니다. provider는 OAuth registration id입니다. */
    public Optional<User> findBySocial(String registrationId, String providerUserId) {
        validateProviderUserId(providerUserId);
        return users.findByProvider(registrationId.toUpperCase(Locale.ROOT), providerUserId);
    }

    /**
     * 가입 동의를 마친 소셜 사용자를 닉네임을 자동 생성해 가입시킵니다. 이미 가입된 계정이면 그 회원을 돌려줍니다.
     * provider는 OAuth registration id이고, 동의 시각은 사용자가 동의한 시각입니다.
     */
    public User signUp(String registrationId, String providerUserId, String profileName,
                       LocalDateTime termsAgreedAt, LocalDateTime privacyAgreedAt) {
        validateProviderUserId(providerUserId);
        String provider = registrationId.toUpperCase(Locale.ROOT);
        var existing = users.findByProvider(provider, providerUserId);
        if (existing.isPresent()) {
            return existing.get();
        }

        String base = profileName == null ? "" : NON_NICKNAME.matcher(profileName).replaceAll("");
        if (base.length() < 2) {
            base = DEFAULT_NICKNAME;
        }
        for (int sequence = 0; sequence < 10_000; sequence++) {
            String suffix = sequence == 0 ? "" : "#" + sequence;
            String candidate = base.substring(0, Math.min(base.length(), MAX_NICKNAME_LENGTH - suffix.length()))
                    + suffix;
            try {
                users.insert(provider, providerUserId, candidate, termsAgreedAt, privacyAgreedAt);
                return users.findByProvider(provider, providerUserId).orElseThrow();
            } catch (DuplicateKeyException ex) {
                existing = users.findByProvider(provider, providerUserId);
                if (existing.isPresent()) {
                    return existing.get();
                }
            }
        }
        throw new BusinessException(ErrorCode.NICKNAME_GENERATION_FAILED);
    }

    @Transactional(readOnly = true)
    public UserResponse getMe(long userId) {
        return UserResponse.from(findUser(userId));
    }

    @Transactional(readOnly = true)
    public NicknameCheckResponse checkNickname(long userId, String nickname) {
        validateNickname(nickname);
        return new NicknameCheckResponse(nickname, !users.existsNicknameOfOtherUser(nickname, userId));
    }

    @Transactional
    public UserResponse changeNickname(long userId, String nickname) {
        User current = users.findByIdForUpdate(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        if (current.getNickname().equals(nickname)) {
            return UserResponse.from(current);
        }
        validateNickname(nickname);
        try {
            users.updateNickname(userId, nickname);
        } catch (DuplicateKeyException ex) {
            throw new BusinessException(ErrorCode.DUPLICATE_NICKNAME);
        }
        return UserResponse.from(findUser(userId));
    }

    @Transactional(readOnly = true)
    public List<MyPostResponse> getMyPosts(long userId) {
        return users.findMyPosts(userId);
    }

    @Transactional(readOnly = true)
    public WithdrawalPreviewResponse getWithdrawalPreview(long userId) {
        return WithdrawalPreviewResponse.of(userId, users.countWithdrawalTargets(userId));
    }

    /**
     * 회원을 지우면 local_posts·comments·travel_courses·guide_recruits·guide_applications·refresh_tokens는
     * FK(ON DELETE CASCADE)로 함께 지워집니다.
     * 누른 좋아요는 남는 글의 like_count와 맞도록 먼저 취소합니다.
     * 추천 글과 모집 글 사진은 글에 붙이지 않은 업로드까지 삭제 대기로 표시하고, 커밋되면 디스크에서도 지웁니다.
     * 모임 전인 모집 글은 지우기 전에 연결된 채팅방에 취소를 알립니다. 채팅방을 잠그므로 채팅 정리보다 먼저 부릅니다.
     * 채팅방과 메시지는 남기고, 1:1 방은 읽기 전용으로 바꿉니다. 채팅 첨부(CHAT)는 남는 메시지에 붙지 않은 것만 지웁니다.
     * 채팅 정리는 회원 행을 잠그기 전에 불러야 합니다. 순서가 반대면 같은 순간에 상대가 1:1 방을 열 때 교착이 납니다.
     * 그다음 회원 행을 잠가, 탈퇴 중에 새 사진이 올라와 주인 없이 남지 않게 합니다.
     */
    @Transactional
    public void withdraw(long userId) {
        recruits.notifyWithdrawal(userId);
        chats.handleWithdrawal(userId);
        users.findByIdForUpdate(userId).orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        files.markForDeletionByUploader(userId, FileDomainType.LOCAL_POST);
        files.markForDeletionByUploader(userId, FileDomainType.GUIDE_RECRUIT);
        likes.cancelAll(userId);
        users.deleteById(userId);
    }

    private User findUser(long userId) {
        return users.findById(userId).orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
    }

    private static void validateProviderUserId(String providerUserId) {
        if (providerUserId == null || providerUserId.isBlank()
                || providerUserId.length() > MAX_PROVIDER_USER_ID_LENGTH) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
    }

    private static void validateNickname(String nickname) {
        if (nickname == null || !NICKNAME.matcher(nickname).matches()) {
            throw new BusinessException(ErrorCode.INVALID_NICKNAME);
        }
    }
}
