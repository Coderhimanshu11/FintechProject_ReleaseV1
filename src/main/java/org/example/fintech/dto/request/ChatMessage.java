package org.example.fintech.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ChatMessage(
        @NotBlank String role,
        @NotBlank @Size(max = 4000) String content
) {
}
