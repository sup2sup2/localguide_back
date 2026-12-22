package com.masil.content.support;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class PlaceFeaturesTest {
    @ParameterizedTest
    @CsvSource({
            "해운대해수욕장, 바다", "부산 송도해상케이블카, 바다", "서울 운현궁, 역사", "영월 장릉(단종) [유네스코 세계유산], 역사",
            "종묘 [유네스코 세계유산], 역사", "북촌한옥마을, 역사", "조계사(서울), 사찰", "선암사, 사찰", "통인시장, 시장",
            "국립현대미술관 서울관, 전시", "설악산, 자연", "순천만국가정원, 자연",
            "부산 감천문화마을, 골목", "비진도, 바다", "소등섬, 바다", "금샘탕, 온천", "양떼목장, 체험", "N서울타워, 전망"})
    void readsTheFeatureFromTheName(String name, String expected) {
        assertThat(PlaceFeatures.find(name, null, 12)).first().isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({"롯데호텔 부산", "카페 울산", "정동진 강릉", "서울역사", "한국수자원공사", "쌈지길", "달마고도"})
    void ordinaryNamesHaveNoFeatureWhereTheTypeIsTooBroad(String name) {
        assertThat(PlaceFeatures.find(name, null, 12)).doesNotContain("자연", "사찰", "바다");
    }

    @Test
    void theTypeIsAFeatureExceptForTheBroadOne() {
        assertThat(PlaceFeatures.find("산속의친구", null, 39)).containsExactly("맛집");
        assertThat(PlaceFeatures.find("쌈지길", null, 12)).isEmpty();
        assertThat(PlaceFeatures.find("쌈지길", null, null)).isEmpty();
        assertThat(PlaceFeatures.find(null, null, null)).isEmpty();
    }

    @Test
    void aPassingWordInTheTextIsNotAFeature() {
        assertThat(PlaceFeatures.find("쌈지길", "멀리 바다가 보이는 언덕이다.", 12)).isEmpty();
        assertThat(PlaceFeatures.find("쌈지길", "바다 위를 걷는다. 해안 산책로가 있고 파도가 가깝다.", 12))
                .containsExactly("바다");
    }

    @Test
    void aLongTextGivesOnlyItsTwoMainFeatures() {
        String text = "바다와 해변과 파도와 포구. 숲과 계곡과 폭포. 전시와 작품. 조선과 고려.";
        assertThat(PlaceFeatures.find("어떤 곳", text, 12)).containsExactly("바다", "자연");
    }
}
