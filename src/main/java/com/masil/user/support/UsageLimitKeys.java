package com.masil.user.support;

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.HexFormat;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.stereotype.Component;

import com.masil.global.exception.BusinessException;
import com.masil.global.exception.ErrorCode;
import com.masil.user.dao.UserDao;
import com.masil.user.domain.User;

/**
 * 회원별 하루 횟수를 셀 때 쓰는 키입니다. 탈퇴하고 다시 가입하면 회원 번호는 바뀌지만 소셜 계정은 그대로이므로, 번호로 세면
 * 재가입할 때마다 횟수가 처음으로 돌아갑니다. 카카오와 구글로 따로 가입한 회원은 다른 사람으로 셉니다.
 * <p>
 * 소셜 계정 번호는 값의 범위가 좁아 해시만으로는 되짚을 수 있습니다. 그래서 서버를 켤 때마다 새로 만드는 비밀값을 섞습니다.
 * 키는 서버 메모리에서만 쓰고 저장하거나 로그에 남기지 않습니다. 서버를 다시 켜면 횟수도 키도 처음부터입니다.
 */
@Component
public class UsageLimitKeys {
    private static final String ALGORITHM = "HmacSHA256";

    private final UserDao users;
    private final SecretKeySpec secret;

    public UsageLimitKeys(UserDao users) {
        this.users = users;
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        secret = new SecretKeySpec(bytes, ALGORITHM);
    }

    /** 회원을 DB에서 읽으므로 횟수를 셀 때(AI에 보내기 직전)만 부릅니다. 그사이 탈퇴한 회원이면 401 UNAUTHORIZED입니다. */
    public String of(long userId) {
        User user = users.findById(userId).orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(secret);
            return HexFormat.of().formatHex(mac.doFinal((user.getProvider() + ":" + user.getProviderUserId())
                    .getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException | InvalidKeyException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
