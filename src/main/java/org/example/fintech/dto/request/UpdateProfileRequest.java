package org.example.fintech.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** All fields optional; only non-blank values are applied. */
public record UpdateProfileRequest(
        @Size(max = 100) String fullName,
        @Email String email,
        @Pattern(regexp = "^\\+?[0-9 -]{7,20}$", message = "Phone number format is invalid") String phoneNumber
) {
}
