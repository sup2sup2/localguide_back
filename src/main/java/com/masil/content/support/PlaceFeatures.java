package com.masil.content.support;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 장소의 이름과 설명, 콘텐츠 유형에서 바다·역사·맛집 같은 특징을 찾습니다.
 * 관광지(12)는 산과 궁궐이 함께 들어 있는 유형이라 유형만으로는 특징을 알 수 없습니다.
 */
public final class PlaceFeatures {
    private static final Map<Integer, String> TYPE_NAMES = Map.of(14, "문화시설", 15, "축제", 28, "레포츠",
            32, "숙소", 38, "쇼핑", 39, "맛집");

    /** 설명에는 지나가는 말로도 나오므로 이만큼 되풀이될 때만 특징으로 봅니다. */
    private static final int MIN_MENTIONS = 2;
    /** 설명에서 찾는 특징 수입니다. 설명이 길수록 특징이 끝없이 늘어나는 것을 막습니다. */
    private static final int MAX_FROM_TEXT = 2;

    private static final Pattern BRACKETS = Pattern.compile("\\([^)]*\\)|\\[[^]]*]");

    private enum Theme {
        SEA("바다", "바다|해변|해수욕장|해안|등대|포구|해상|해양|갯벌|(?<!공)항$|섬$|(?<!고|궁|지|인)도$",
                "바다|바닷|해변|해수욕장|해안|등대|포구|갯벌|파도|섬[이은을에의과 ]"),
        NATURE("자연", "숲|수목원|휴양림|계곡|폭포|둘레길|생태|정원|호수|습지|공원|동굴|오름$"
                + "|(?<!부|울|군|익|서|안|오|경|양|아|논|마|일|용)산$",
                "숲|계곡|폭포|등산|수목원|휴양림|습지|생태|호수|억새|단풍|산책로"),
        HISTORY("역사", "궁$|궁궐|(?<!강)릉$|왕릉|대릉원|종묘|고분|유적|유산|사적|산성|읍성|서원$|향교|고택|한옥|생가|역사|박물관"
                + "|첨성대|월지$|민속|기념관|관아|석탑",
                "유적|문화유산|문화재|사적|보물|국보|조선|고려|신라|백제|고구려|가야|왕릉|궁궐|역사|장군"),
        TEMPLE("사찰", "사찰|[가-힣]{2}(?<!역|공|회|청|약|박|본|지)사$", "사찰|절집|대웅전|스님|불교|불상|법당"),
        EXHIBITION("전시", "미술관|박물관|갤러리|전시|아트|문학관|과학관", "전시|미술관|갤러리|작품"),
        MARKET("시장", "시장$|오일장|5일장|먹자골목", "전통시장|재래시장|시장 골목|오일장|상인|노점"),
        ALLEY("골목", "골목|벽화|문화마을|거리$|단길$|로수길$", "골목|벽화|달동네"),
        VIEW("전망", "전망|타워|야경|스카이워크", "전망|야경|일출|일몰|노을"),
        HOT_SPRING("온천", "온천|스파$|[가-힣]탕$", "온천|찜질"),
        EXPERIENCE("체험", "체험|목장|농원|농장", "체험");

        private final String label;
        private final Pattern name;
        private final Pattern text;

        Theme(String label, String name, String text) {
            this.label = label;
            this.name = Pattern.compile(name);
            this.text = Pattern.compile(text);
        }
    }

    private PlaceFeatures() {
    }

    /**
     * 뚜렷한 것부터 담은 특징입니다. 이름에서 찾은 것, 설명에 많이 나온 것, 콘텐츠 유형 순서이고 없으면 비어 있습니다.
     *
     * @param text 설명입니다. 모르면 null입니다.
     * @param contentTypeId 모르면 null입니다.
     */
    public static Set<String> find(String name, String text, Integer contentTypeId) {
        Set<String> features = new LinkedHashSet<>();
        String plainName = name == null ? "" : BRACKETS.matcher(name).replaceAll("").strip();
        // "종묘 [유네스코 세계유산]"처럼 괄호 안에만 특징이 있는 이름도 있어 원래 이름도 봅니다.
        for (Theme theme : Theme.values()) {
            if (theme.name.matcher(plainName).find() || name != null && theme.name.matcher(name).find()) {
                features.add(theme.label);
            }
        }
        features.addAll(fromText(text));
        String type = contentTypeId == null ? null : TYPE_NAMES.get(contentTypeId);
        if (type != null) {
            features.add(type);
        }
        return features;
    }

    private static List<String> fromText(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        record Mention(String label, long count) {
        }
        List<Mention> mentions = new ArrayList<>();
        for (Theme theme : Theme.values()) {
            long count = theme.text.matcher(text).results().count();
            if (count >= MIN_MENTIONS) {
                mentions.add(new Mention(theme.label, count));
            }
        }
        return mentions.stream().sorted(Comparator.comparingLong(Mention::count).reversed())
                .limit(MAX_FROM_TEXT).map(Mention::label).toList();
    }
}
