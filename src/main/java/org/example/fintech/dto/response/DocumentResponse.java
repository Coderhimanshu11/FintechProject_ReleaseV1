package org.example.fintech.dto.response;

import org.example.fintech.model.Document;
import org.example.fintech.model.enums.DocumentCategory;
import java.time.LocalDateTime;

public record DocumentResponse(
        Long id,
        String fileName,
        String contentType,
        long sizeBytes,
        DocumentCategory category,
        LocalDateTime createdAt
) {
    public static DocumentResponse from(Document d) {
        return new DocumentResponse(d.getId(), d.getFileName(), d.getContentType(),
                d.getSizeBytes(), d.getCategory(), d.getCreatedAt());
    }
}
