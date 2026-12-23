package com.masil.user.service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;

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
import com.masil.user.support.NicknameTurns;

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
    private static final int MAX_SEQUENCE = 9_999;
    private static final int MAX_PROVIDER_USER_ID_LENGTH = 100;
    private final UserDao users;
    private final FileService files;
    private final LikeService likes;
    private final ChatWithdrawalService chats;
    private final GuideRecruitService recruits;
    private final TransactionOperations transactions;
    private final NicknameTurns nicknameTurns = new NicknameTurns();

    /** 소셜 계정으로 가입한 회원을 찾습니다. provider는 OAuth registration id입니다. */
    public Optional<User> findBySocial(String registrationId, String providerUserId) {
        validateProviderUserId(providerUserId);
        return users.findByProvider(registrationId.toUpperCase(Locale.ROOT), providerUserId);
    }

    /**
     * 가입 동의를 마친 소셜 사용자를 닉네임을 자동 생성해 가입시킵니다. 이미 가입된 계정이면 그 회원을 돌려줍니다.
     * provider는 OAuth registration id이고, 동의 시각은 사용자가 동의한 시각입니다.
     * <p>
     * 이름이 이미 쓰이면 가장 작은 빈 번호를 붙입니다. 번호마다 INSERT를 실패해 보면 같은 이름이 많을수록 느려지고, 실패한
     * INSERT가 남긴 잠금 때문에 함께 가입하는 사람들이 교착합니다. 그래서 같은 이름은 {@link NicknameTurns}로 줄을 세우고
     * 쓰인 번호를 먼저 읽습니다. 앞사람이 커밋한 번호가 보이려면 READ COMMITTED 트랜잭션에서 불러야 합니다(SignupService).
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
        String name = nickname(base, 0);
        // 뒤만 다른 긴 이름은 줄이면 같아져 번호가 겹칠 수 있으므로, 번호가 가장 길 때 남는 앞부분으로 줄을 세웁니다.
        String shared = nickname(base, MAX_SEQUENCE).replaceFirst("#.*", "");
        return nicknameTurns.run(shared,
                () -> insertWithFreeNickname(provider, providerUserId, name, termsAgreedAt, privacyAgreedAt));
    }

    private User insertWithFreeNickname(String provider, String providerUserId, String base,
                                        LocalDateTime termsAgreedAt, LocalDateTime privacyAgreedAt) {
        // 회원 번호는 0이 없으므로 누구든 쓰고 있는지 봅니다.
        int sequence = users.existsNicknameOfOtherUser(base, 0) ? nextFreeSequence(base, 0) : 0;
        while (sequence <= MAX_SEQUENCE) {
            try {
                users.insert(provider, providerUserId, nickname(base, sequence), termsAgreedAt, privacyAgreedAt);
                return users.findByProvider(provider, providerUserId).orElseThrow();
            } catch (DuplicateKeyException ex) {
                var existing = users.findByProvider(provider, providerUserId);
                if (existing.isPresent()) {
                    return existing.get();
                }
                sequence = nextFreeSequence(base, sequence);
            }
        }
        throw new BusinessException(ErrorCode.NICKNAME_GENERATION_FAILED);
    }

    /** 번호가 0이면 이름 그대로, 아니면 "#번호"를 붙입니다. 전체 12자에 맞춰 이름의 뒤를 줄입니다. */
    private static String nickname(String base, int sequence) {
        String suffix = sequence == 0 ? "" : "#" + sequence;
        return base.substring(0, Math.min(base.length(), MAX_NICKNAME_LENGTH - suffix.length())) + suffix;
    }

    /** after보다 큰 번호 중 아직 쓰이지 않은 가장 작은 번호입니다. 자릿수마다 줄인 이름이 다를 수 있어 나누어 찾습니다. */
    private int nextFreeSequence(String base, int after) {
        int sequence = after + 1;
        while (sequence <= MAX_SEQUENCE) {
            String first = nickname(base, sequence);
            String prefix = first.substring(0, first.indexOf('#') + 1);
            // DB는 닉네임의 대소문자를 구분하지 않으므로 번호만 비교합니다.
            Set<String> taken = users.findNicknames(prefix, first.length()).stream()
                    .map(name -> name.substring(prefix.length())).collect(Collectors.toSet());
            int digits = first.length() - prefix.length();
            while (Integer.toString(sequence).length() == digits) {
                if (!taken.contains(Integer.toString(sequence))) {
                    return sequence;
                }
                sequence++;
            }
        }
        return sequence;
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
     * <p>
     * 좋아요를 누른 글, 직접 쓴 글, 댓글을 단 글은 맨 먼저 잠급니다. 댓글을 지우는 요청도 글을 먼저 잠그므로
     * 줄을 섭니다. 파일·채팅 잠금을 쥔 채 글을 기다리면, 같은 글에 좋아요를 누른 회원들이 함께 탈퇴할 때 교착합니다. 글 ID는 탈퇴 트랜잭션을 열기 전에 읽습니다. 안에서 읽으면 스냅숏이 일찍 생겨, 글을 기다리는 동안
     * 생긴 채팅방을 놓칩니다. 읽은 뒤에 누른 좋아요는 {@link LikeService#cancelAll}이 다시 찾습니다.
     * <p>
     * 이 안에서 새 트랜잭션(REQUIRES_NEW)을 열지 않습니다. 요청 하나가 DB 연결을 두 개 쓰면, 연결 풀만큼 겹친 탈퇴가 서로 두 번째
     * 연결을 기다리며 서버 전체가 멈춥니다.
     */
    public void withdraw(long userId) {
        List<Long> postIds = likes.findPostIdsToLock(userId);
        transactions.executeWithoutResult(status -> withdraw(userId, postIds));
    }

    private void withdraw(long userId, List<Long> postIds) {
        likes.lockPosts(postIds);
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
