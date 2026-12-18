package org.example.fintech.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record BeneficiaryRequest(
        @NotBlank @Size(max = 100) String name,
        @NotBlank @Size(max = 20) String accountNumber,
        @Size(max = 50) String nickname
) {
}
