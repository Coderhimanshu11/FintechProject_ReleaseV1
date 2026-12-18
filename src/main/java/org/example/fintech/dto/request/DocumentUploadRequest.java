package org.example.fintech.dto.request;

import jakarta.validation.constraints.NotNull;
import org.example.fintech.model.enums.DocumentCategory;
import org.springframework.web.multipart.MultipartFile;

/** Multipart payload for {@code POST /api/v1/documents}. */
public record DocumentUploadRequest(
        @NotNull MultipartFile file,
        DocumentCategory category
) {
    public DocumentCategory categoryOrDefault() {
        return category != null ? category : DocumentCategory.OTHER;
    }
}
