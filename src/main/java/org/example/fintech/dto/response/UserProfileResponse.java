package org.example.fintech.dto.response;

import org.example.fintech.model.User;
import org.example.fintech.model.enums.KycStatus;
import org.example.fintech.model.enums.Role;
import java.time.LocalDateTime;

public record UserProfileResponse(
        String username,
        String email,
        String fullName,
        String phoneNumber,
        Role role,
        KycStatus kycStatus,
        LocalDateTime createdAt
) {
    public static UserProfileResponse from(User user) {
        return new UserProfileResponse(user.getUsername(), user.getEmail(), user.getFullName(),
                user.getPhoneNumber(), user.getRole(), user.getKycStatus(), user.getCreatedAt());
    }
}
