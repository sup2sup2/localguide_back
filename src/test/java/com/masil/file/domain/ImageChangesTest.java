package com.masil.file.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import com.masil.file.dto.ImageOrder;

class ImageChangesTest {
    @Test
    void onlyChangedPhotosAreListed() {
        assertChanges(saved(), List.of(5L, 6L), "", "", "5:1 6:2");
        assertChanges(saved(5, 6), List.of(5L, 6L), "", "", "");
        assertChanges(saved(5, 6), List.of(5L, 6L, 7L), "", "", "7:3");
        assertChanges(saved(5, 6, 7), List.of(5L, 7L), "6", "", "");
        assertChanges(saved(5, 6), List.of(6L, 7L), "5", "", "7:3");
        assertChanges(saved(5, 6), List.of(6L, 5L), "", "5:3", "");
        assertChanges(saved(5, 6, 7), List.of(8L, 7L, 5L), "6", "7:5 5:6", "8:4");
        assertChanges(saved(5, 6), List.of(), "5 6", "", "");
    }

    /** 새 순서 값은 지워진 사진이 쓰던 값과도 겹치지 않습니다. 그래야 고치는 도중에 고유 키와 부딪치지 않습니다. */
    @Test
    void ordersAlreadyUsedAreNotUsedAgain() {
        List<ImageOrder> saved = saved(1, 2, 3, 4);
        for (List<Long> next : List.of(List.of(4L, 3L, 2L, 1L), List.of(9L, 1L), List.of(2L, 9L, 1L, 8L))) {
            var changes = new ImageChanges(saved, next);
            assertThat(Stream.concat(changes.getMoved().stream(), changes.getAdded().stream())
                    .map(ImageOrder::getSortOrder)).doesNotHaveDuplicates().allMatch(order -> order > 4);
        }
    }

    private static void assertChanges(List<ImageOrder> saved, List<Long> next, String removed, String moved,
                                      String added) {
        var changes = new ImageChanges(saved, next);
        assertThat(String.join(" ", changes.getRemoved().stream().map(String::valueOf).toList())).isEqualTo(removed);
        assertThat(text(changes.getMoved())).isEqualTo(moved);
        assertThat(text(changes.getAdded())).isEqualTo(added);
    }

    private static String text(List<ImageOrder> images) {
        return String.join(" ", images.stream().map(image -> image.getFileId() + ":" + image.getSortOrder()).toList());
    }

    private static List<ImageOrder> saved(long... fileIds) {
        List<ImageOrder> images = new ArrayList<>();
        for (long fileId : fileIds) {
            images.add(new ImageOrder(fileId, images.size() + 1));
        }
        return images;
    }
}
