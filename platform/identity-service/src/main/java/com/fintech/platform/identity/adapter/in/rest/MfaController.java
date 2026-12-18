package com.fintech.platform.identity.adapter.in.rest;

import com.fintech.platform.identity.adapter.in.rest.IdentityDtos.MfaActivateRequest;
import com.fintech.platform.identity.adapter.in.rest.IdentityDtos.MfaEnrollResponse;
import com.fintech.platform.identity.application.port.in.MfaUseCase;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/v1/mfa/totp")
class MfaController {

    private final MfaUseCase mfa;

    MfaController(MfaUseCase mfa) {
        this.mfa = mfa;
    }

    @PostMapping("/enroll")
    MfaEnrollResponse enroll(@AuthenticationPrincipal Jwt jwt) {
        return MfaEnrollResponse.from(mfa.enrollTotp(UUID.fromString(jwt.getSubject())));
    }

    @PostMapping("/activate")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void activate(@AuthenticationPrincipal Jwt jwt,
                  @Valid @RequestBody MfaActivateRequest request) {
        mfa.activateTotp(UUID.fromString(jwt.getSubject()), request.code());
    }
}
