package org.example.fintech.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.example.fintech.dto.request.ChangePasswordRequest;
import org.example.fintech.dto.request.UpdateProfileRequest;
import org.example.fintech.dto.response.UserProfileResponse;
import org.example.fintech.exception.ApiException;
import org.example.fintech.model.User;
import org.example.fintech.model.enums.AuditAction;
import org.example.fintech.repository.UserRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Profile self-service for the authenticated user. */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuditService auditService;

    @Transactional(readOnly = true)
    public User requireByUsername(String username) {
        return userRepository.findByUsername(username)
                .orElseThrow(() -> ApiException.notFound("User not found"));
    }

    @Transactional(readOnly = true)
    public UserProfileResponse profile(String username) {
        return UserProfileResponse.from(requireByUsername(username));
    }

    @Transactional
    public UserProfileResponse updateProfile(String username, UpdateProfileRequest request) {
        User user = requireByUsername(username);
        boolean changed = false;

        if (hasText(request.fullName()) && !request.fullName().equals(user.getFullName())) {
            user.setFullName(request.fullName());
            changed = true;
        }
        if (hasText(request.email()) && !request.email().equals(user.getEmail())) {
            if (userRepository.existsByEmail(request.email())) {
                throw ApiException.conflict("Email already in use");
            }
            user.setEmail(request.email());
            changed = true;
        }
        if (hasText(request.phoneNumber()) && !request.phoneNumber().equals(user.getPhoneNumber())) {
            user.setPhoneNumber(request.phoneNumber());
            changed = true;
        }

        if (changed) {
            auditService.record(username, AuditAction.PROFILE_UPDATED, null);
            log.info("profile updated user={}", username);
        } else {
            log.debug("profile update with no effective changes user={}", username);
        }
        return UserProfileResponse.from(user);
    }

    @Transactional
    public void changePassword(String username, ChangePasswordRequest request) {
        User user = requireByUsername(username);
        if (!passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
            log.warn("password change rejected: current password mismatch user={}", username);
            throw ApiException.badRequest("Current password is incorrect");
        }
        if (passwordEncoder.matches(request.newPassword(), user.getPasswordHash())) {
            throw ApiException.badRequest("New password must differ from the current password");
        }
        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        auditService.record(username, AuditAction.PASSWORD_CHANGED, null);
        log.info("password changed user={}", username);
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
