package com.masil.content.support;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.masil.content.dto.RegionRow;

/**
 * TourAPI 법정동 지역 코드(lDongRegnCd 2자리 + lDongSignguCd 3자리)와 주소를 regions의 내부 코드로 바꿉니다.
 * <ul>
 *   <li>두 값을 이은 5자리 코드가 지역 마스터에 있으면 그 시/군/구입니다. (예: 11 + 620 → 11620)</li>
 *   <li>세종처럼 lDongRegnCd 자체가 5자리 코드로 오면 그 값을 씁니다.</li>
 *   <li>시/군/구가 지역 마스터에 없으면(예: 구가 생기기 전 코드인 화성시 41590) 주소로 시/군/구를 찾고, 못 찾으면 시/도입니다.</li>
 *   <li>코드가 없으면 주소 첫 단어로 시/도를, 다음 단어로 시/군/구를 찾습니다.</li>
 * </ul>
 * 시/도도 식별할 수 없으면 null입니다. (docs/features/contents.md 지역 코드 규칙)
 */
public class RegionResolver {
    /** 주소에 쓰이는 줄인 이름과 바뀌기 전 이름입니다. 정식 이름은 지역 마스터에서 읽습니다. */
    private static final Map<String, String> SIDO_ALIASES = Map.ofEntries(
            Map.entry("서울", "11"), Map.entry("부산", "26"), Map.entry("대구", "27"), Map.entry("인천", "28"),
            Map.entry("광주", "12"), Map.entry("광주광역시", "12"), Map.entry("전남", "12"), Map.entry("전라남도", "12"),
            Map.entry("전남광주", "12"), Map.entry("대전", "30"), Map.entry("울산", "31"), Map.entry("세종", "36"),
            Map.entry("경기", "41"), Map.entry("충북", "43"), Map.entry("충남", "44"), Map.entry("경북", "47"),
            Map.entry("경남", "48"), Map.entry("제주", "50"), Map.entry("제주도", "50"), Map.entry("강원", "51"),
            Map.entry("강원도", "51"), Map.entry("전북", "52"), Map.entry("전라북도", "52"));

    private final Set<String> codes = new HashSet<>();
    private final Map<String, String> sidoByName = new HashMap<>(SIDO_ALIASES);
    /** 시/도 코드 → (띄어쓰기를 뺀 시/군/구 이름 → 코드) */
    private final Map<String, Map<String, String>> sigunguByName = new HashMap<>();

    public RegionResolver(List<RegionRow> regions) {
        for (RegionRow region : regions) {
            codes.add(region.getRegionCode());
            if (region.getLevel() == 1) {
                sidoByName.put(region.getSidoName(), region.getSidoCode());
            } else if (region.getSigunguName() != null) {
                sigunguByName.computeIfAbsent(region.getSidoCode(), key -> new HashMap<>())
                        .put(compact(region.getSigunguName()), region.getRegionCode());
            }
        }
    }

    public String resolve(String lDongRegnCd, String lDongSignguCd, String addr1) {
        String regn = lDongRegnCd == null ? "" : lDongRegnCd.strip();
        String signgu = lDongSignguCd == null ? "" : lDongSignguCd.strip();
        if (regn.length() == 5 && codes.contains(regn)) {
            return regn;
        }
        if (regn.length() == 2 && codes.contains(regn)) {
            if (signgu.length() == 3 && codes.contains(regn + signgu)) {
                return regn + signgu;
            }
            String byAddress = sigunguFromAddress(regn, words(addr1));
            return byAddress != null ? byAddress : regn;
        }
        String[] words = words(addr1);
        String sido = words.length == 0 ? null : sidoByName.get(words[0]);
        if (sido == null || !codes.contains(sido)) {
            return null;
        }
        String byAddress = sigunguFromAddress(sido, words);
        return byAddress != null ? byAddress : sido;
    }

    /** 주소 두 번째 단어(구가 있는 시면 두·세 번째 단어)를 시/도 안의 시/군/구 이름과 맞춥니다. */
    private String sigunguFromAddress(String sido, String[] words) {
        Map<String, String> names = sigunguByName.get(sido);
        if (names == null || words.length < 2) {
            return null;
        }
        if (words.length >= 3) {
            String cityAndGu = names.get(words[1] + words[2]);
            if (cityAndGu != null) {
                return cityAndGu;
            }
        }
        return names.get(words[1]);
    }

    private static String[] words(String address) {
        return address == null || address.isBlank() ? new String[0] : address.strip().split("\\s+");
    }

    private static String compact(String name) {
        return name.replace(" ", "");
    }
}
