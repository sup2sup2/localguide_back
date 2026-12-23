package com.masil.global.text;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class VisibleTextTest {
    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" \t\n", "\u00A0\u3000", "\u200B", "\uFEFF\u2060", "\u200D\u200E", "\u3164", "\u115F\u1160",
            "\uFFA0", "\u2800", "\u0000", " \u200B \u3164 "})
    void textWithNothingToSeeIsBlank(String text) {
        assertThat(VisibleText.isBlank(text)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"가", ".", "\u200B가\u200B", "👨\u200D👩\u200D👧", "ㅋ", "ᄀ\u1160"})
    void anyVisibleCharacterIsEnough(String text) {
        assertThat(VisibleText.isBlank(text)).isFalse();
    }

    @Test
    void supplementaryCharactersAreReadAsOneCharacter() {
        assertThat(VisibleText.isBlank("😀")).isFalse();
        // U+E0001(언어 태그)은 두 칸을 쓰는 서식 문자입니다.
        assertThat(VisibleText.isBlank(Character.toString(0xE0001))).isTrue();
    }
}
