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

    @Test
    void longNameKeepsExtensionWithin255Characters() {
        String cleaned = FileNames.clean("가".repeat(300) + ".jpeg");
        assertThat(cleaned).hasSize(FileNames.MAX_ORIGINAL_NAME).endsWith(".jpeg");
    }

    private static void assertUnsupported(String name, FileDomainType domainType) {
        assertThatThrownBy(() -> FileNames.extension(name, domainType))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.UNSUPPORTED_FILE_TYPE);
    }
}
