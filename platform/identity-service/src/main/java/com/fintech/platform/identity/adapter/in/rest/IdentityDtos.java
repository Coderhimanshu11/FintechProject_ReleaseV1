package com.fintech.platform.identity.adapter.in.rest;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fintech.platform.identity.application.port.in.AuthUseCase.LoginCommand;
import com.fintech.platform.identity.application.port.in.AuthUseCase.RegisterCommand;
import com.fintech.platform.identity.application.port.in.AuthUseCase.TokenPair;
import com.fintech.platform.identity.application.port.in.MfaUseCase.EnrollResult;
import com.fintech.platform.identity.application.port.in.UserQueries.MeView;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

final class IdentityDtos {

    private IdentityDtos() {
    }

    record RegisterRequest(
            @NotBlank @Size(min = 3, max = 50)
            @Pattern(regexp = "^[a-zA-Z0-9._-]+$",
                    message = "letters, digits, '.', '_' and '-' only")
            String username,
            @NotBlank @Email @Size(max = 255) String email,
            @NotBlank @Size(min = 12, max = 72,
                    message = "password must be 12-72 characters") String password
    ) {
        RegisterCommand toCommand() {
            return new RegisterCommand(username, email, password);
        }
    }

    record LoginRequest(@NotBlank String username, @NotBlank String password) {
        LoginCommand toCommand() {
            return new LoginCommand(username, password);
        }
    }

    record RefreshRequest(@NotBlank String refreshToken) {
    }

    record MfaVerifyRequest(@NotBlank String mfaToken, @NotBlank String code) {
    }

    record MfaActivateRequest(@NotBlank String code) {
    }

    record TokenResponse(String accessToken, String refreshToken, String tokenType,
                         long expiresInSeconds) {
        static TokenResponse from(TokenPair pair) {
            return new TokenResponse(pair.accessToken(), pair.refreshToken(), "Bearer",
                    pair.expiresInSeconds());
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record LoginResponse(boolean mfaRequired, String mfaToken, TokenResponse tokens) {
        static LoginResponse challenge(String mfaToken) {
            return new LoginResponse(true, mfaToken, null);
        }

        static LoginResponse success(TokenResponse tokens) {
            return new LoginResponse(false, null, tokens);
        }
    }

    record MfaEnrollResponse(String secret, String otpauthUri, List<String> recoveryCodes) {
        static MfaEnrollResponse from(EnrollResult result) {
            return new MfaEnrollResponse(result.secret(), result.otpauthUri(),
                    result.recoveryCodes());
        }
    }

    record MeResponse(String id, String username, String email, List<String> roles,
                      boolean mfaEnabled) {
        static MeResponse from(MeView view) {
            return new MeResponse(view.id().toString(), view.username(), view.email(),
                    view.roles().stream().map(Enum::name).sorted().toList(),
                    view.mfaEnabled());
        }
    }

    record ClientTokenResponse(String accessToken, String tokenType, long expiresInSeconds,
                               String scope) {
    }
}
