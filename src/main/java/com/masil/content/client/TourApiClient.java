package com.masil.content.client;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import tools.jackson.databind.JsonNode;

@Component
public class TourApiClient {
    private static final Logger LOG = LoggerFactory.getLogger(TourApiClient.class);

    private final RestClient client;
    private final String key;

    public TourApiClient(@Value("${masil.tour-api.key}") String key) {
        this.key = key;
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofSeconds(5));
        client = RestClient.builder().requestFactory(factory)
                .baseUrl("https://apis.data.go.kr/B551011/KorService2").build();
    }

    public Optional<String> overview(long id) {
        if (key.isBlank() || id < 1) {
            return Optional.empty();
        }
        try {
            JsonNode result = client.get().uri(uri -> uri.path("/detailCommon2")
                            .queryParam("serviceKey", "{key}").queryParam("contentId", id)
                            .queryParam("MobileOS", "ETC").queryParam("MobileApp", "Masil")
                            .queryParam("_type", "json").build(Map.of("key", key)))
                    .retrieve().body(JsonNode.class);
            if (result == null) {
                return Optional.empty();
            }
            JsonNode items = result.path("response").path("body").path("items").path("item");
            JsonNode item = items.isArray() ? items.path(0) : items;
            String overview = item.path("overview").asString("");
            return overview.isBlank() ? Optional.empty() : Optional.of(overview);
        } catch (RestClientException ex) {
            // The exception message can contain the request URL with the service key, so log only the type.
            LOG.warn("TourAPI overview request failed for {} ({})", id, ex.getClass().getSimpleName());
            return Optional.empty();
        }
    }
}
