package com.masil.user.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.masil.user.dao.UserDao;
import com.masil.user.domain.User;

class UsageLimitKeysTest {
    private final UserDao users = mock(UserDao.class);
    private final UsageLimitKeys keys = new UsageLimitKeys(users);

    @Test
    void theKeyFollowsTheSocialAccountNotTheMemberNumber() {
        user(1L, "KAKAO", "3141592653");
        user(2L, "KAKAO", "3141592653");
        user(3L, "GOOGLE", "3141592653");
        user(4L, "KAKAO", "3141592654");

        assertThat(keys.of(2L)).isEqualTo(keys.of(1L));
        assertThat(keys.of(3L)).isNotEqualTo(keys.of(1L));
        assertThat(keys.of(4L)).isNotEqualTo(keys.of(1L));
    }

    /** 서버마다 다른 비밀값을 섞으므로 소셜 계정 번호를 하나씩 대 보며 되짚을 수 없습니다. */
    @Test
    void theKeyDoesNotRevealTheAccount() {
        user(1L, "KAKAO", "3141592653");
        assertThat(keys.of(1L)).hasSize(64).doesNotContain("3141592653")
                .isNotEqualTo(new UsageLimitKeys(users).of(1L));
    }

    @Test
    void aMemberWhoLeftIsUnauthorized() {
        when(users.findById(1L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> keys.of(1L)).isInstanceOfSatisfying(BusinessException.class,
                ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.UNAUTHORIZED));
    }

    private void user(long userId, String provider, String providerUserId) {
        when(users.findById(userId)).thenReturn(Optional.of(
                new User(userId, provider, providerUserId, "회원", "USER", null, null, null, null)));
    }
}
