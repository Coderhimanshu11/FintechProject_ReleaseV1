package org.example.fintech.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.example.fintech.dto.request.LoginRequest;
import org.example.fintech.dto.request.RegisterRequest;
import org.example.fintech.dto.response.AuthResponse;
import org.example.fintech.exception.ApiException;
import org.example.fintech.model.Account;
import org.example.fintech.model.User;
import org.example.fintech.model.enums.AuditAction;
import org.example.fintech.model.enums.KycStatus;
import org.example.fintech.model.enums.Role;
import org.example.fintech.repository.UserRepository;
import org.example.fintech.security.JwtService;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authenticationManager;
    private final JwtService jwtService;
    private final AccountService accountService;
    private final AuditService auditService;

    @Transactional
    public AuthResponse register(RegisterRequest request) {
        if (userRepository.existsByUsername(request.username())) {
            throw ApiException.conflict("Username already taken");
        }
        if (userRepository.existsByEmail(request.email())) {
            throw ApiException.conflict("Email already registered");
        }
        User user = userRepository.save(User.builder()
                .username(request.username())
                .email(request.email())
                .passwordHash(passwordEncoder.encode(request.password()))
                .fullName(request.fullName())
                .role(Role.USER)
                .kycStatus(KycStatus.NOT_STARTED)
                .enabled(true)
                .build());
        Account account = accountService.createDefaultAccount(user);

        auditService.record(user.getUsername(), AuditAction.USER_REGISTERED,
                "Default account " + account.getAccountNumber());
        log.info("user registered user={} userId={} defaultAccount={}",
                user.getUsername(), user.getId(), account.getAccountNumber());
        return new AuthResponse(
                jwtService.generateToken(user.getUsername(), user.getRole()),
                user.getUsername(),
                account.getAccountNumber());
    }

    /**
     * Not transactional on purpose: a failed authentication must still leave an
     * audit row behind, which a rolled-back transaction would discard.
     */
    public AuthResponse login(LoginRequest request) {
        try {
            authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(request.username(), request.password()));
        } catch (AuthenticationException ex) {
            log.warn("login failed user={} reason={}", request.username(), ex.getClass().getSimpleName());
            auditService.record(request.username(), AuditAction.USER_LOGIN_FAILED, ex.getClass().getSimpleName());
            throw ex;
        }
        User user = userRepository.findByUsername(request.username())
                .orElseThrow(() -> ApiException.notFound("User not found"));
        auditService.record(user.getUsername(), AuditAction.USER_LOGIN, null);
        log.info("login ok user={}", user.getUsername());
        return new AuthResponse(
                jwtService.generateToken(user.getUsername(), user.getRole()),
                user.getUsername(),
                null);
    }
}
