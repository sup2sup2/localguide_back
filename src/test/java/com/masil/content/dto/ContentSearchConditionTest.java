package com.masil.content.dto;

import static org.assertj.core.api.Assertions.assertThat;

import java.text.Normalizer;

import org.junit.jupiter.api.Test;

class ContentSearchConditionTest {
    /** DB에는 완성된 글자로 들어 있으므로, 맥에서 복사한 글자(NFD)도 완성된 글자로 바꿔 찾습니다. */
    @Test
    void decomposedKeywordIsComposed() {
        assertThat(keyword(Normalizer.normalize("한옥 마을", Normalizer.Form.NFD))).isEqualTo("한옥 마을");
        assertThat(keyword(Normalizer.normalize("각".repeat(100), Normalizer.Form.NFD))).isEqualTo("각".repeat(100));
        assertThat(keyword("  ")).isNull();
        assertThat(keyword(null)).isNull();
    }

    private static String keyword(String text) {
        return ContentSearchCondition.of("ALL", null, null, null, text, "latest", 1, null).getKeyword();
    }
}
