package com.fintech.platform.customer.adapter.out.storage;

import com.fintech.platform.customer.application.port.out.DocumentStoragePort;
import com.fintech.platform.customer.config.CustomerProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

import java.time.Clock;
import java.time.Duration;
import java.util.Optional;

/**
 * S3-compatible object storage (MinIO in dev, S3 in production). Pre-signed URLs are
 * time-boxed by design: an upload link that outlives its purpose is a data-exfiltration
 * vector, so uploads expire in minutes and downloads faster still.
 */
@Component
class S3DocumentStorageAdapter implements DocumentStoragePort {

    private static final Logger log = LoggerFactory.getLogger(S3DocumentStorageAdapter.class);

    private final S3Client s3Client;
    private final S3Presigner presigner;
    private final CustomerProperties properties;
    private final Clock clock;

    S3DocumentStorageAdapter(S3Client s3Client, S3Presigner presigner,
                             CustomerProperties properties, Clock clock) {
        this.s3Client = s3Client;
        this.presigner = presigner;
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    public PresignedUrl presignUpload(String storageKey, String contentType) {
        Duration ttl = Duration.ofMinutes(properties.storage().uploadUrlTtlMinutes());
        var presigned = presigner.presignPutObject(PutObjectPresignRequest.builder()
                .signatureDuration(ttl)
                .putObjectRequest(PutObjectRequest.builder()
                        .bucket(properties.storage().bucket())
                        .key(storageKey)
                        .contentType(contentType)
                        .build())
                .build());
        return new PresignedUrl(presigned.url().toString(), clock.instant().plus(ttl));
    }

    @Override
    public PresignedUrl presignDownload(String storageKey) {
        Duration ttl = Duration.ofMinutes(properties.storage().downloadUrlTtlMinutes());
        var presigned = presigner.presignGetObject(GetObjectPresignRequest.builder()
                .signatureDuration(ttl)
                .getObjectRequest(GetObjectRequest.builder()
                        .bucket(properties.storage().bucket())
                        .key(storageKey)
                        .build())
                .build());
        return new PresignedUrl(presigned.url().toString(), clock.instant().plus(ttl));
    }

    @Override
    public Optional<ObjectMetadata> head(String storageKey) {
        try {
            HeadObjectResponse response = s3Client.headObject(HeadObjectRequest.builder()
                    .bucket(properties.storage().bucket())
                    .key(storageKey)
                    .build());
            return Optional.of(new ObjectMetadata(response.contentType(),
                    response.contentLength()));
        } catch (NoSuchKeyException e) {
            return Optional.empty();
        } catch (S3Exception e) {
            // 404 arrives as a generic S3Exception on HEAD (no response body to parse).
            if (e.statusCode() == 404) {
                return Optional.empty();
            }
            log.error("Object storage HEAD failed for key {}", storageKey, e);
            throw e;
        }
    }
}
