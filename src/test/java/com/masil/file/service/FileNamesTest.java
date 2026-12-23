package com.masil.file.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.masil.file.domain.FileDomainType;
import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;

class FileNamesTest {
    @Test
    void extensionIsLowercasedAndTakenAfterLastDot() {
        assertThat(FileNames.extension("PHOTO.JPG", FileDomainType.LOCAL_POST)).isEqualTo("jpg");
        assertThat(FileNames.extension("a.Png", FileDomainType.LOCAL_POST)).isEqualTo("png");
        assertThat(FileNames.extension("archive.tar.zip", FileDomainType.CHAT)).isEqualTo("zip");
        // 이중 확장자는 마지막 것만 봅니다. 저장 이름은 UUID.확장자라 앞부분은 실행되지 않습니다.
        assertThat(FileNames.extension("shell.php.png", FileDomainType.LOCAL_POST)).isEqualTo("png");
        assertThat(FileNames.contentType("jpeg")).isEqualTo("image/jpeg");
        assertThat(FileNames.contentType("txt")).isEqualTo("text/plain");
    }

    @Test
    void domainTypeDecidesAllowedExtensions() {
        for (String ext : new String[] {"jpg", "jpeg", "png", "gif", "webp"}) {
            assertThat(FileNames.extension("a." + ext, FileDomainType.LOCAL_POST)).isEqualTo(ext);
            assertThat(FileNames.extension("a." + ext, FileDomainType.CHAT)).isEqualTo(ext);
        }
        for (String ext : new String[] {"pdf", "txt", "zip"}) {
            assertThat(FileNames.extension("a." + ext, FileDomainType.CHAT)).isEqualTo(ext);
            assertUnsupported("a." + ext, FileDomainType.LOCAL_POST);
        }
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"noext", "trailing.", ".png", "image.png.exe", "page.html", "image.svg", "a.jp g"})
    void unsupportedOrMissingExtensionIsRejected(String name) {
        assertUnsupported(name, FileDomainType.CHAT);
    }

    @Test
    void cleanStripsPathsAndControlCharacters() {
        assertThat(FileNames.clean("C:\\Users\\me\\사진.png")).isEqualTo("사진.png");
        assertThat(FileNames.clean("../../etc/passwd.txt")).isEqualTo("passwd.txt");
        assertThat(FileNames.clean(" a\r\nb.png ")).isEqualTo("ab.png");
        assertThat(FileNames.clean(null)).isNull();
        assertThat(FileNames.clean("dir/")).isNull();
        assertThat(FileNames.clean("  ")).isNull();
    }

    /** 방향을 바꾸는 글자가 있으면 "사진gpj.zip"이 "사진piz.jpg"처럼 보입니다. 이모지를 잇는 글자(U+200D)는 둡니다. */
    @Test
    void cleanRemovesCharactersThatChangeTheTextDirection() {
        assertThat(FileNames.clean("사진\u202Egpj.zip")).isEqualTo("사진gpj.zip");
        for (char mark : "\u061C\u200E\u200F\u202A\u202B\u202C\u202D\u202E\u2066\u2067\u2068\u2069".toCharArray()) {
            assertThat(FileNames.clean(mark + "a" + mark + ".png" + mark)).isEqualTo("a.png");
        }
        assertThat(FileNames.clean("\u202E")).isNull();
        assertThat(FileNames.clean("👨\u200D👩.png")).isEqualTo("👨\u200D👩.png");
    }

    @Test
    void longNameKeepsExtensionWithin255Characters() {
        String cleaned = FileNames.clean("가".repeat(300) + ".jpeg");
        assertThat(cleaned).hasSize(FileNames.MAX_ORIGINAL_NAME).endsWith(".jpeg");
    }

    @Test
    void longNameIsNotCutInsideAnEmoji() {
        // 자르는 자리(250)에 이모지의 앞 칸이 걸립니다.
        String cleaned = FileNames.clean("a" + "😀".repeat(200) + ".jpeg");
        assertThat(cleaned).isEqualTo("a" + "😀".repeat(124) + ".jpeg");
        assertThat(FileNames.clean("😀".repeat(200) + ".jpeg")).isEqualTo("😀".repeat(125) + ".jpeg");
    }

    private static void assertUnsupported(String name, FileDomainType domainType) {
        assertThatThrownBy(() -> FileNames.extension(name, domainType))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.UNSUPPORTED_FILE_TYPE);
    }
}
