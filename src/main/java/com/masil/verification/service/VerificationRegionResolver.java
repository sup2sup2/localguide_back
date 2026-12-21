package com.masil.verification.service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.stereotype.Component;

import com.masil.verification.dao.LocalVerificationDao;
import com.masil.verification.dto.ReverseGeocodeResult;
import com.masil.verification.dto.VerificationRegion;

import lombok.RequiredArgsConstructor;

/**
 * TMAP 역지오코딩 결과를 regions의 시/군/구(level 2) 코드로 바꿉니다.
 * <ol>
 *   <li>법정동 코드 앞 5자리가 regions의 시/군/구에 있으면 그 코드입니다.</li>
 *   <li>없으면 시/도 이름(city_do)과 시/군/구 이름(gu_gun)으로 찾습니다. 시/도 이름은 {@link #SIDO_ALIASES}를 먼저 보고,
 *       없으면 regions의 정식 이름으로 찾습니다. 2026-06-30 통합 전 코드(29xxx·46xxx)는 regions에 없어 1단계에서 찾지
 *       못하고 이 단계로 오며, 통합 전 이름(광주광역시·전라남도 등)은 별칭으로 전남광주통합특별시(12)가 됩니다.
 *       구가 있는 시는 '수원시 장안구'처럼 띄어쓰기를 빼고 맞춥니다.</li>
 *   <li>gu_gun으로 못 찾으면 첫 주소의 두·세 번째 단어로 찾고, 시/도에 시/군/구가 하나뿐이면(세종) 그것입니다.</li>
 * </ol>
 * 찾지 못하면 빈 값입니다.
 */
@Component
@RequiredArgsConstructor
public class VerificationRegionResolver {
    /** 정식 이름이 아닌 시/도 이름입니다. 정식 이름은 regions에서 읽습니다. (content RegionResolver와 같은 목록) */
    static final Map<String, String> SIDO_ALIASES = Map.ofEntries(
            Map.entry("서울", "11"), Map.entry("부산", "26"), Map.entry("대구", "27"), Map.entry("인천", "28"),
            Map.entry("광주", "12"), Map.entry("광주광역시", "12"), Map.entry("전남", "12"), Map.entry("전라남도", "12"),
            Map.entry("전남광주", "12"), Map.entry("대전", "30"), Map.entry("울산", "31"), Map.entry("세종", "36"),
            Map.entry("경기", "41"), Map.entry("충북", "43"), Map.entry("충남", "44"), Map.entry("경북", "47"),
            Map.entry("경남", "48"), Map.entry("제주", "50"), Map.entry("제주도", "50"), Map.entry("강원", "51"),
            Map.entry("강원도", "51"), Map.entry("전북", "52"), Map.entry("전라북도", "52"));

    private final LocalVerificationDao dao;

    public Optional<String> resolve(ReverseGeocodeResult geo) {
        String code = geo.getLegalDongCode();
        if (code.length() >= 5 && code.substring(0, 5).chars().allMatch(Character::isDigit)) {
            Optional<VerificationRegion> byCode = dao.findSigungu(code.substring(0, 5));
            if (byCode.isPresent()) {
                return Optional.of(byCode.get().getRegionCode());
            }
        }
        String[] words = geo.getAddress().isEmpty() ? new String[0] : geo.getAddress().split("\\s+");
        String sidoName = !geo.getSidoName().isEmpty() ? geo.getSidoName() : (words.length > 0 ? words[0] : "");
        String sidoCode = sidoCode(sidoName);
        if (sidoCode == null) {
            return Optional.empty();
        }
        List<VerificationRegion> sigungus = dao.findSigungusBySido(sidoCode);
        Map<String, String> byName = new HashMap<>();
        for (VerificationRegion region : sigungus) {
            if (region.getSigunguName() != null) {
                byName.put(compact(region.getSigunguName()), region.getRegionCode());
            }
        }
        if (!geo.getSigunguName().isEmpty()) {
            String match = byName.get(compact(geo.getSigunguName()));
            if (match != null) {
                return Optional.of(match);
            }
        }
        if (words.length >= 3 && byName.containsKey(words[1] + words[2])) {
            return Optional.of(byName.get(words[1] + words[2]));
        }
        if (words.length >= 2 && byName.containsKey(words[1])) {
            return Optional.of(byName.get(words[1]));
        }
        if (sigungus.size() == 1) {
            return Optional.of(sigungus.getFirst().getRegionCode());
        }
        return Optional.empty();
    }

    private String sidoCode(String name) {
        if (name.isEmpty()) {
            return null;
        }
        String alias = SIDO_ALIASES.get(name);
        return alias != null ? alias : dao.findSidoCodeByName(name);
    }

    private static String compact(String name) {
        return name.replaceAll("\\s+", "");
    }
}
