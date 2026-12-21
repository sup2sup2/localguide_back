package com.masil.admin.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDateTime;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;

import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;

class AdminUserSearchConditionTest {
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 22, 10, 0);

    @Test
    void blankValuesMeanNoFilterAndLikeCharactersAreEscaped() {
        var all = AdminUserSearchCondition.of(" ", "", 1, 12, NOW);
        assertThat(all.getNicknamePattern()).isNull();
        assertThat(all.getVerificationStatus()).isNull();
        assertThat(all.getOffset()).isZero();

        var search = AdminUserSearchCondition.of(" a%_!b ", "EXPIRED", 3, 10, NOW);
        assertThat(search.getNicknamePattern()).isEqualTo("%a!%!_!!b%");
        assertThat(search.getVerificationStatus()).isEqualTo("EXPIRED");
        assertThat(search.getOffset()).isEqualTo(20);
        assertThat(search.getNow()).isEqualTo(NOW);
    }

    @Test
    void invalidConditionsAreInvalidPageRequest() {
        assertInvalid(() -> AdminUserSearchCondition.of(null, "verified", 1, 12, NOW));
        assertInvalid(() -> AdminUserSearchCondition.of("가".repeat(13), null, 1, 12, NOW));
        assertInvalid(() -> AdminUserSearchCondition.of(null, null, 0, 12, NOW));
        assertInvalid(() -> AdminUserSearchCondition.of(null, null, 1001, 12, NOW));
        assertInvalid(() -> AdminUserSearchCondition.of(null, null, 1, 0, NOW));
        assertInvalid(() -> AdminUserSearchCondition.of(null, null, 1, 51, NOW));
        assertThat(AdminUserSearchCondition.of("가".repeat(12), "NONE", 1000, 50, NOW).getSize()).isEqualTo(50);
    }

    private static void assertInvalid(ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOfSatisfying(BusinessException.class,
                ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.INVALID_PAGE_REQUEST));
    }
}
