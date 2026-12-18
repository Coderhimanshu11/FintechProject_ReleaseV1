package org.example.fintech.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record ChatResponse(
        String reply,
        String model,
        boolean fallback
) {
}
