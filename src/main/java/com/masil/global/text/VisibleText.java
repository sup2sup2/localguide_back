package com.masil.global.text;

/** 화면에 보이는 글자가 있는지 확인합니다. 글자를 지우지는 않습니다(이모지를 잇는 U+200D 같은 문자가 깨지지 않게). */
public final class VisibleText {
    private VisibleText() {
    }

    /** null이거나 공백, 제어·서식 문자, 한글 채움 문자처럼 보이지 않는 글자뿐이면 true입니다. */
    public static boolean isBlank(String text) {
        return text == null || text.codePoints().allMatch(VisibleText::isInvisible);
    }

    private static boolean isInvisible(int codePoint) {
        if (Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint)) {
            return true;
        }
        return switch (codePoint) {
            // 한글 채움 문자(초성, 중성, 호환, 반각)와 빈 점자
            case 0x115F, 0x1160, 0x3164, 0xFFA0, 0x2800 -> true;
            default -> {
                int type = Character.getType(codePoint);
                yield type == Character.CONTROL || type == Character.FORMAT;
            }
        };
    }
}
