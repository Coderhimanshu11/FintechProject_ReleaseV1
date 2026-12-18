package com.fintech.platform.identity.application.port.in;

public interface AuthUseCase {

    TokenPair register(RegisterCommand command);

    LoginResult login(LoginCommand command);

    TokenPair verifyMfa(String mfaToken, String code);

    TokenPair refresh(String refreshToken);

    void logout(String refreshToken);

    record RegisterCommand(String username, String email, String password) {
    }

    record LoginCommand(String username, String password) {
    }

    record TokenPair(String accessToken, String refreshToken, long expiresInSeconds) {
    }

    /** Either {@code tokens} (MFA off) or {@code mfaToken} (MFA challenge) is set. */
    record LoginResult(TokenPair tokens, String mfaToken) {

        public static LoginResult success(TokenPair tokens) {
            return new LoginResult(tokens, null);
        }

        public static LoginResult mfaChallenge(String mfaToken) {
            return new LoginResult(null, mfaToken);
        }

        public boolean mfaRequired() {
            return mfaToken != null;
        }
    }
}
