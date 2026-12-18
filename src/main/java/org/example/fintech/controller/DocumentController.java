package org.example.fintech.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.example.fintech.dto.request.DocumentUploadRequest;
import org.example.fintech.dto.response.DocumentResponse;
import org.example.fintech.service.DocumentService;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import java.security.Principal;
import java.util.List;

@RestController
@RequestMapping("/api/v1/documents")
@RequiredArgsConstructor
public class DocumentController {

    private final DocumentService documentService;

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public DocumentResponse upload(Principal principal, @Valid @ModelAttribute DocumentUploadRequest request) {
        return documentService.upload(principal.getName(), request);
    }

    @GetMapping
    public List<DocumentResponse> list(Principal principal) {
        return documentService.list(principal.getName());
    }

    @GetMapping("/{id}/download")
    public ResponseEntity<Resource> download(Principal principal, @PathVariable Long id) {
        var downloadable = documentService.download(principal.getName(), id);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"" + downloadable.document().getFileName() + "\"")
                .contentType(MediaType.parseMediaType(downloadable.document().getContentType()))
                .body(downloadable.resource());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(Principal principal, @PathVariable Long id) {
        documentService.delete(principal.getName(), id);
    }
}
