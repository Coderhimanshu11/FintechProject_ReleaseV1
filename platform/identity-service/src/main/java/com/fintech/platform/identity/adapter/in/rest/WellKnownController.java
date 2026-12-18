package com.fintech.platform.identity.adapter.in.rest;

import com.fintech.platform.identity.application.port.out.TokenSignerPort;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** JWKS publication — the contract every resource server validates against. */
@RestController
class WellKnownController {

    private final TokenSignerPort signer;

    WellKnownController(TokenSignerPort signer) {
        this.signer = signer;
    }

    @GetMapping(value = "/.well-known/jwks.json", produces = MediaType.APPLICATION_JSON_VALUE)
    String jwks() {
        return signer.jwkSetJson();
    }
}
