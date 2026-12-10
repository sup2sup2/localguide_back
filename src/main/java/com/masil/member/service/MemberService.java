package com.masil.member.service;

import java.util.regex.Pattern;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.masil.member.dao.MemberDao;
import com.masil.member.domain.Member;

@Service
public class MemberService {
    private static final Pattern NICKNAME = Pattern.compile("[\\p{IsHangul}A-Za-z0-9]{2,12}");
    private static final Pattern NON_NICKNAME = Pattern.compile("[^\\p{IsHangul}A-Za-z0-9]");
    private final MemberDao members;

    public MemberService(MemberDao members) {
        this.members = members;
    }

    public Member signIn(String provider, String providerId, String profileName) {
        if (providerId == null || providerId.isBlank() || providerId.length() > 191) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        var existing = members.forProvider(provider, providerId);
        if (existing.isPresent()) {
            return existing.get();
        }

        String base = profileName == null ? "" : NON_NICKNAME.matcher(profileName).replaceAll("");
        if (base.length() < 2) {
            base = "마실회원";
        }
        for (int sequence = 0; sequence < 10_000; sequence++) {
            String suffix = sequence == 0 ? "" : "#" + sequence;
            String candidate = base.substring(0, Math.min(base.length(), 12 - suffix.length())) + suffix;
            try {
                members.create(provider, providerId, candidate);
                return members.forProvider(provider, providerId).orElseThrow();
            } catch (DuplicateKeyException ex) {
                existing = members.forProvider(provider, providerId);
                if (existing.isPresent()) {
                    return existing.get();
                }
            }
        }
        throw new ResponseStatusException(HttpStatus.CONFLICT, "사용 가능한 닉네임을 만들지 못했습니다.");
    }

    @Transactional
    public Member changeNickname(long id, String nickname) {
        var current = members.lock(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
        if (current.nickname().equals(nickname)) {
            return current;
        }
        if (nickname == null || !NICKNAME.matcher(nickname).matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "닉네임은 한글·영문·숫자 2~12자로 입력해 주세요.");
        }
        try {
            members.rename(id, nickname);
        } catch (DuplicateKeyException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 사용 중인 닉네임입니다.");
        }
        return members.find(id).orElseThrow();
    }

    @Transactional
    public void withdraw(long id) {
        if (members.delete(id) != 1) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
    }
}
