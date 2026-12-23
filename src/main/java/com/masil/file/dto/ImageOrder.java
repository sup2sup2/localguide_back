package com.masil.file.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 글에 붙은 사진 하나와 그 순서 값입니다. 순서 값은 앞뒤만 나타내므로 1부터 이어지지 않을 수 있습니다. */
@Getter
@NoArgsConstructor
@AllArgsConstructor
public class ImageOrder {
    private long fileId;
    private int sortOrder;
}
