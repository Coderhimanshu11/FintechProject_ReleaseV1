package com.fintech.platform.identity.adapter.in.rest;

import com.fintech.platform.identity.adapter.in.rest.IdentityDtos.LoginRequest;
import com.fintech.platform.identity.adapter.in.rest.IdentityDtos.LoginResponse;
import com.fintech.platform.identity.adapter.in.rest.IdentityDtos.MfaVerifyRequest;
import com.fintech.platform.identity.adapter.in.rest.IdentityDtos.RefreshRequest;
import com.fintech.platform.identity.adapter.in.rest.IdentityDtos.RegisterRequest;
import com.fintech.platform.identity.adapter.in.rest.IdentityDtos.TokenResponse;
import com.fintech.platform.identity.application.port.in.AuthUseCase;
import com.fintech.platform.identity.application.port.in.AuthUseCase.LoginResult;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/v1/auth")
class AuthController {

    private final AuthUseCase auth;

    AuthController(AuthUseCase auth) {
        this.auth = auth;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    TokenResponse register(@Valid @RequestBody RegisterRequest request) {
        return TokenResponse.from(auth.register(request.toCommand()));
    }

    @PostMapping("/login")
    LoginResponse login(@Valid @RequestBody LoginRequest request) {
        LoginResult result = auth.login(request.toCommand());
        return result.mfaRequired()
                ? LoginResponse.challenge(result.mfaToken())
                : LoginResponse.success(TokenResponse.from(result.tokens()));
    }

    @PostMapping("/mfa/verify")
    TokenResponse verifyMfa(@Valid @RequestBody MfaVerifyRequest request) {
        return TokenResponse.from(auth.verifyMfa(request.mfaToken(), request.code()));
    }

    @PostMapping("/refresh")
    TokenResponse refresh(@Valid @RequestBody RefreshRequest request) {
        return TokenResponse.from(auth.refresh(request.refreshToken()));
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void logout(@Valid @RequestBody RefreshRequest request) {
        auth.logout(request.refreshToken());
    }
}
