package com.masil;

import java.util.TimeZone;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class MasilApplication {
    static {
        // LocalDateTime.now()가 서버 설정과 상관없이 DB 세션(+09:00)과 같은 한국 시간이 되게 합니다.
        // main이 아니라 여기 두어야 main을 거치지 않는 @SpringBootTest에도 적용됩니다.
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Seoul"));
    }

    public static void main(String[] args) {
        SpringApplication.run(MasilApplication.class, args);
    }
}
