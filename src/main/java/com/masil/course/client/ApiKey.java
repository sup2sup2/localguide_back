package com.masil.course.client;

import lombok.extern.slf4j.Slf4j;

/** 외부 API 키를 HTTP 헤더에 넣기 전에 확인합니다. */
@Slf4j
public final class ApiKey {
    private ApiKey() {
    }

    /**
     * 앞뒤 공백을 지웁니다. 한글이나 보이지 않는 글자가 섞여 쓸 수 없는 키면 빈 문자열입니다.
     * 그런 키를 헤더에 넣으면 요청할 때 예외 메시지에 키가 그대로 담겨 로그에 남습니다. 그래서 키 이름만 알립니다.
     */
    public static String usable(String name, String key) {
        String value = key.strip();
        if (value.chars().allMatch(c -> c > ' ' && c <= '~')) {
            return value;
        }
        log.error("{} is ignored: it has characters that an API key cannot contain", name);
        return "";
    }
}
