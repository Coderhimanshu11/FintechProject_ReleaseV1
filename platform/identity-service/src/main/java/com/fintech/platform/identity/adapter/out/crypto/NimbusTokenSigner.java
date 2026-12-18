package com.fintech.platform.identity.adapter.out.crypto;

import com.fintech.platform.identity.application.port.out.TokenSignerPort;
import com.fintech.platform.identity.config.IdentityProperties;
import com.fintech.platform.identity.domain.exception.InvalidTokenException;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.text.ParseException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Map;
import java.util.UUID;

/**
 * RS256 signing with Nimbus. Dev generates an ephemeral 2048-bit key at startup
 * (logged loudly — restarting invalidates all outstanding tokens); production injects
 * a PEM via secret and rotates by publishing the successor kid in JWKS first
 * (design §5).
 */
@Component
class NimbusTokenSigner implements TokenSignerPort {

    private static final Logger log = LoggerFactory.getLogger(NimbusTokenSigner.class);

    private final RSAKey rsaKey;
    private final RSASSASigner jwsSigner;
    private final RSASSAVerifier jwsVerifier;
    private final String issuer;
    private final Clock clock;

    NimbusTokenSigner(IdentityProperties properties, Clock clock) {
        this.issuer = properties.issuer();
        this.clock = clock;
        KeyPair keyPair = generateKeyPair();
        this.rsaKey = new RSAKey.Builder((RSAPublicKey) keyPair.getPublic())
                .privateKey((RSAPrivateKey) keyPair.getPrivate())
                .keyID(UUID.randomUUID().toString())
                .build();
        try {
            this.jwsSigner = new RSASSASigner(rsaKey);
            this.jwsVerifier = new RSASSAVerifier(rsaKey.toRSAPublicKey());
        } catch (JOSEException e) {
            throw new IllegalStateException("Unable to initialize JWT signer", e);
        }
        log.warn("Signing with an EPHEMERAL dev RSA key (kid={}) — inject a PEM for production",
                rsaKey.getKeyID());
    }

    @Override
    public String sign(String subject, Map<String, Object> claims, Duration ttl) {
        Instant now = clock.instant();
        JWTClaimsSet.Builder builder = new JWTClaimsSet.Builder()
                .subject(subject)
                .issuer(issuer)
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plus(ttl)))
                .jwtID(UUID.randomUUID().toString());
        claims.forEach(builder::claim);
        try {
            SignedJWT jwt = new SignedJWT(
                    new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(rsaKey.getKeyID()).build(),
                    builder.build());
            jwt.sign(jwsSigner);
            return jwt.serialize();
        } catch (JOSEException e) {
            throw new IllegalStateException("JWT signing failed", e);
        }
    }

    @Override
    public Map<String, Object> verifyAndGetClaims(String token) {
        try {
            SignedJWT jwt = SignedJWT.parse(token);
            if (!jwt.verify(jwsVerifier)) {
                throw new InvalidTokenException("Bad signature");
            }
            JWTClaimsSet claims = jwt.getJWTClaimsSet();
            if (!issuer.equals(claims.getIssuer())) {
                throw new InvalidTokenException("Unexpected issuer");
            }
            if (claims.getExpirationTime() == null
                    || claims.getExpirationTime().toInstant().isBefore(clock.instant())) {
                throw new InvalidTokenException("Token expired");
            }
            return claims.getClaims();
        } catch (ParseException | JOSEException e) {
            throw new InvalidTokenException("Malformed token");
        }
    }

    @Override
    public String jwkSetJson() {
        return new JWKSet(rsaKey.toPublicJWK()).toString();
    }

    @Override
    public RSAPublicKey publicKey() {
        try {
            return rsaKey.toRSAPublicKey();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    private static KeyPair generateKeyPair() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("RSA unavailable", e);
        }
    }
}
