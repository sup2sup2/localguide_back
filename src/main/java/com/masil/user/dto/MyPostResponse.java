package com.masil.user.dto;

import java.time.LocalDateTime;

import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
public class MyPostResponse {
    private String postId;
    private String title;
    private boolean hidden;
    private LocalDateTime createdAt;
}
