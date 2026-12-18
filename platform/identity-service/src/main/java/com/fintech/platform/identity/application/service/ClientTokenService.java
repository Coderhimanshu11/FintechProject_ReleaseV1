package com.fintech.platform.identity.application.service;

import com.fintech.platform.identity.application.port.in.ClientTokenUseCase;
import com.fintech.platform.identity.application.port.out.TokenSignerPort;
import com.fintech.platform.identity.config.IdentityProperties;
import com.fintech.platform.identity.domain.exception.InvalidCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

/**
 * client_credentials issuance for the bounded set of internal services. Clients are
 * config-registered (design §4); secrets are hashed at startup so plaintext lives only
 * in the injected configuration, never in the heap longer than needed.
 */
@Service
public class ClientTokenService implements ClientTokenUseCase {

    private final TokenSignerPort signer;
    private final IdentityProperties properties;
    private final PasswordEncoder passwordEncoder;
    private final Map<String, RegisteredClient> clients = new HashMap<>();

    public ClientTokenService(TokenSignerPort signer, IdentityProperties properties,
                              PasswordEncoder passwordEncoder) {
        this.signer = signer;
        this.properties = properties;
        this.passwordEncoder = passwordEncoder;
        for (IdentityProperties.ServiceClient client : properties.clients()) {
            clients.put(client.clientId(), new RegisteredClient(
                    passwordEncoder.encode(client.secret()), client.scopes()));
        }
    }

    @Override
    public ClientToken issue(String clientId, String clientSecret) {
        RegisteredClient client = clients.get(clientId);
        if (client == null || !passwordEncoder.matches(clientSecret, client.secretHash())) {
            throw new InvalidCredentialsException();
        }
        long ttl = properties.accessTokenTtlSeconds();
        String token = signer.sign(clientId, Map.of(
                        TokenIssuer.CLAIM_TOKEN_USE, TokenIssuer.TOKEN_USE_CLIENT,
                        TokenIssuer.CLAIM_SCOPE, client.scopes()),
                Duration.ofSeconds(ttl));
        return new ClientToken(token, ttl, client.scopes());
    }

    private record RegisteredClient(String secretHash, String scopes) {
    }
}
