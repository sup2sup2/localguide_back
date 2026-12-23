package com.masil.file.domain;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.masil.file.dto.ImageOrder;

import lombok.Getter;

/**
 * 글의 사진 목록을 새 목록으로 바꾸려면 실제로 고쳐야 하는 행만 담습니다. 그대로인 사진은 어디에도 없습니다.
 * <p>
 * 행을 모두 지우고 다시 넣으면, 방금 지운 (글, 순서)와 파일 번호를 다시 쓰면서 InnoDB가 고유 키의 이웃 구간까지 잠급니다.
 * 사진 표에는 고유 키가 둘이라 서로 다른 글을 고치는 요청끼리도 교착했습니다. 그래서 순서를 바꾸거나 더하는 사진에는
 * 지금까지의 가장 큰 값보다 큰 순서 값을 줍니다. 쓰던 값을 다시 쓰지 않으므로 고치는 도중에 고유 키와 부딪치지도 않습니다.
 */
@Getter
public final class ImageChanges {
    private final List<Long> removed;
    private final List<ImageOrder> moved = new ArrayList<>();
    private final List<ImageOrder> added = new ArrayList<>();

    /** saved는 지금 저장된 사진이고, fileIds는 겹치지 않는 파일 번호를 보여 줄 순서대로 담은 새 목록입니다. */
    public ImageChanges(List<ImageOrder> saved, List<Long> fileIds) {
        Map<Long, Integer> orders = new LinkedHashMap<>();
        saved.forEach(image -> orders.put(image.getFileId(), image.getSortOrder()));
        removed = orders.keySet().stream().filter(fileId -> !fileIds.contains(fileId)).toList();
        int largest = orders.values().stream().mapToInt(Integer::intValue).max().orElse(0);
        int previous = 0;
        for (Long fileId : fileIds) {
            Integer order = orders.get(fileId);
            if (order == null || order <= previous) {
                (order == null ? added : moved).add(new ImageOrder(fileId, ++largest));
                order = largest;
            }
            previous = order;
        }
    }
}
