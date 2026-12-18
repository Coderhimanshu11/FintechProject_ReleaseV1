package com.fintech.platform.customer.application.port.out;

import java.time.Instant;
import java.util.Optional;

/**
 * Object storage behind a port: the service issues time-limited URLs and inspects
 * objects, but never streams bytes through its own heap.
 */
public interface DocumentStoragePort {

    PresignedUrl presignUpload(String storageKey, String contentType);

    PresignedUrl presignDownload(String storageKey);

    /** Real metadata straight from storage — used to validate what the client claimed. */
    Optional<ObjectMetadata> head(String storageKey);

    record PresignedUrl(String url, Instant expiresAt) {
    }

    record ObjectMetadata(String contentType, long sizeBytes) {
    }
}
