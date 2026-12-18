package com.fintech.platform.identity.application.port.out;

import com.fintech.platform.identity.domain.exception.InvalidTokenException;

import java.security.interfaces.RSAPublicKey;
import java.time.Duration;
import java.util.Map;

/** JWT signing and verification behind a port — key custody lives in one adapter. */
public interface TokenSignerPort {

    String sign(String subject, Map<String, Object> claims, Duration ttl);

    /** Verifies signature, issuer, and expiry; returns claims incl. {@code sub}. */
    Map<String, Object> verifyAndGetClaims(String jwt) throws InvalidTokenException;

    String jwkSetJson();

    RSAPublicKey publicKey();
}
