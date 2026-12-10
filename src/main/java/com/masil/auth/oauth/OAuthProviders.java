package com.masil.auth.oauth;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.config.oauth2.client.CommonOAuth2Provider;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.stereotype.Component;

@Component
public class OAuthProviders implements ClientRegistrationRepository, Iterable<ClientRegistration> {
    private final List<ClientRegistration> registrations;

    public OAuthProviders(@Value("${masil.auth.kakao-client-id}") String kakaoId,
                   @Value("${masil.auth.kakao-client-secret}") String kakaoSecret,
                   @Value("${masil.auth.google-client-id}") String googleId,
                   @Value("${masil.auth.google-client-secret}") String googleSecret) {
        List<ClientRegistration> configured = new ArrayList<>();
        if (!kakaoId.isBlank()) {
            configured.add(ClientRegistration.withRegistrationId("kakao")
                    .clientId(kakaoId).clientSecret(kakaoSecret)
                    .clientAuthenticationMethod(kakaoSecret.isBlank() ? ClientAuthenticationMethod.NONE
                            : ClientAuthenticationMethod.CLIENT_SECRET_POST)
                    .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                    .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
                    .authorizationUri("https://kauth.kakao.com/oauth/authorize")
                    .tokenUri("https://kauth.kakao.com/oauth/token")
                    .userInfoUri("https://kapi.kakao.com/v2/user/me")
                    .userNameAttributeName("id").clientName("Kakao").build());
        }
        if (!googleId.isBlank() && !googleSecret.isBlank()) {
            configured.add(CommonOAuth2Provider.GOOGLE.getBuilder("google")
                    .clientId(googleId).clientSecret(googleSecret).scope("openid", "profile").build());
        }
        registrations = List.copyOf(configured);
    }

    public List<String> ids() {
        return registrations.stream().map(ClientRegistration::getRegistrationId).toList();
    }

    @Override
    public ClientRegistration findByRegistrationId(String registrationId) {
        return registrations.stream().filter(client -> client.getRegistrationId().equals(registrationId))
                .findFirst().orElse(null);
    }

    @Override
    public Iterator<ClientRegistration> iterator() {
        return registrations.iterator();
    }
}
