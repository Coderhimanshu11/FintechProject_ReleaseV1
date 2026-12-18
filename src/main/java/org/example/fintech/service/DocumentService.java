package org.example.fintech.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.example.fintech.dto.request.DocumentUploadRequest;
import org.example.fintech.dto.response.DocumentResponse;
import org.example.fintech.exception.ApiException;
import org.example.fintech.model.Document;
import org.example.fintech.model.User;
import org.example.fintech.model.enums.AuditAction;
import org.example.fintech.repository.DocumentRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** KYC and statement documents stored on the local filesystem under a per-user directory. */
@Slf4j
@Service
@RequiredArgsConstructor
public class DocumentService {

    private static final Set<String> ALLOWED_CONTENT_TYPES = Set.of(
            "application/pdf", "image/jpeg", "image/png");
    private static final int MAX_DOCUMENTS_PER_USER = 50;

    private final DocumentRepository documentRepository;
    private final UserService userService;
    private final AuditService auditService;

    @Value("${app.storage.location:uploads}")
    private String storageLocation;

    @Transactional
    public DocumentResponse upload(String username, DocumentUploadRequest request) {
        MultipartFile file = request.file();
        if (file == null || file.isEmpty()) {
            throw ApiException.badRequest("File is required");
        }
        String contentType = file.getContentType();
        if (contentType == null || !ALLOWED_CONTENT_TYPES.contains(contentType)) {
            log.warn("upload rejected: unsupported content type user={} type={}", username, contentType);
            throw ApiException.unprocessable("Unsupported file type; allowed: " + ALLOWED_CONTENT_TYPES);
        }
        User user = userService.requireByUsername(username);
        if (documentRepository.countByUserId(user.getId()) >= MAX_DOCUMENTS_PER_USER) {
            throw ApiException.unprocessable("Document limit reached (" + MAX_DOCUMENTS_PER_USER + ")");
        }

        String original = file.getOriginalFilename() != null ? file.getOriginalFilename() : "document";
        // Keep only the basename and a safe character set — the stored name is a UUID anyway.
        String safeName = Path.of(original).getFileName().toString().replaceAll("[^a-zA-Z0-9._-]", "_");
        try {
            Path userDir = Path.of(storageLocation, String.valueOf(user.getId()));
            Files.createDirectories(userDir);
            Path target = userDir.resolve(UUID.randomUUID() + "_" + safeName);
            file.transferTo(target.toAbsolutePath());

            Document document = documentRepository.save(Document.builder()
                    .userId(user.getId())
                    .fileName(safeName)
                    .contentType(contentType)
                    .sizeBytes(file.getSize())
                    .storagePath(target.toString())
                    .category(request.categoryOrDefault())
                    .build());
            auditService.record(username, AuditAction.DOCUMENT_UPLOADED,
                    "doc=" + document.getId() + " category=" + document.getCategory());
            log.info("document uploaded user={} doc={} category={} bytes={}",
                    username, document.getId(), document.getCategory(), file.getSize());
            return DocumentResponse.from(document);
        } catch (IOException e) {
            log.error("document storage failed user={} name={}", username, safeName, e);
            throw new UncheckedIOException("Failed to store file", e);
        }
    }

    @Transactional(readOnly = true)
    public List<DocumentResponse> list(String username) {
        User user = userService.requireByUsername(username);
        return documentRepository.findByUserIdOrderByCreatedAtDesc(user.getId()).stream()
                .map(DocumentResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public DownloadableDocument download(String username, Long id) {
        User user = userService.requireByUsername(username);
        Document document = documentRepository.findByIdAndUserId(id, user.getId())
                .orElseThrow(() -> ApiException.notFound("Document not found"));
        Resource resource = new FileSystemResource(document.getStoragePath());
        if (!resource.exists()) {
            log.error("stored file missing user={} doc={} path={}", username, id, document.getStoragePath());
            throw ApiException.notFound("Stored file is missing");
        }
        log.info("document downloaded user={} doc={}", username, id);
        return new DownloadableDocument(document, resource);
    }

    @Transactional
    public void delete(String username, Long id) {
        User user = userService.requireByUsername(username);
        Document document = documentRepository.findByIdAndUserId(id, user.getId())
                .orElseThrow(() -> ApiException.notFound("Document not found"));
        try {
            Files.deleteIfExists(Path.of(document.getStoragePath()));
        } catch (IOException e) {
            // Metadata removal still proceeds; the orphaned file is picked up by housekeeping.
            log.warn("could not delete stored file user={} doc={} path={}: {}",
                    username, id, document.getStoragePath(), e.getMessage());
        }
        documentRepository.delete(document);
        auditService.record(username, AuditAction.DOCUMENT_DELETED, "doc=" + id);
        log.info("document deleted user={} doc={}", username, id);
    }

    public record DownloadableDocument(Document document, Resource resource) {
    }
}
