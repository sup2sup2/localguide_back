package com.masil.admin.dto;

import lombok.Getter;
import lombok.NoArgsConstructor;

/** 원하는 숨김 상태입니다. true면 숨기고 false면 공개합니다. 없으면 400 INVALID_REQUEST입니다. */
@Getter
@NoArgsConstructor
public class AdminHideRequest {
    private Boolean hidden;
}
