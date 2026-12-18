package com.fintech.platform.identity.application.port.in;

public interface ClientTokenUseCase {

    ClientToken issue(String clientId, String clientSecret);

    record ClientToken(String accessToken, long expiresInSeconds, String scope) {
    }
}
