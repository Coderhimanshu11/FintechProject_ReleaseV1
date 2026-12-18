package com.fintech.platform.identity.adapter.in.rest;

import com.fintech.platform.identity.adapter.in.rest.IdentityDtos.ClientTokenResponse;
import com.fintech.platform.identity.application.port.in.ClientTokenUseCase;
import com.fintech.platform.identity.application.port.in.ClientTokenUseCase.ClientToken;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** OAuth2 token endpoint (form-encoded per spec) — client_credentials only in v1. */
@RestController
class OAuthTokenController {

    private static final String GRANT_CLIENT_CREDENTIALS = "client_credentials";

    private final ClientTokenUseCase clientTokens;

    OAuthTokenController(ClientTokenUseCase clientTokens) {
        this.clientTokens = clientTokens;
    }

    @PostMapping(value = "/v1/oauth/token",
            consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    ClientTokenResponse token(@RequestParam("grant_type") String grantType,
                              @RequestParam("client_id") String clientId,
                              @RequestParam("client_secret") String clientSecret) {
        if (!GRANT_CLIENT_CREDENTIALS.equals(grantType)) {
            throw new IllegalArgumentException("Unsupported grant_type: " + grantType);
        }
        ClientToken token = clientTokens.issue(clientId, clientSecret);
        return new ClientTokenResponse(token.accessToken(), "Bearer",
                token.expiresInSeconds(), token.scope());
    }
}
