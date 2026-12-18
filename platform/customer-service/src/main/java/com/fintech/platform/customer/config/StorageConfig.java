package com.fintech.platform.customer.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.BucketAlreadyOwnedByYouException;
import software.amazon.awssdk.services.s3.model.CreateBucketRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

import java.net.URI;

/**
 * S3 client for MinIO (dev) or AWS (production). Path-style access is required by
 * MinIO; on AWS the same setting is harmless. Credentials come from configuration in
 * dev and from IRSA/instance roles in production.
 */
@Configuration
class StorageConfig {

    private static final Logger log = LoggerFactory.getLogger(StorageConfig.class);

    @Bean
    S3Client s3Client(CustomerProperties properties) {
        CustomerProperties.Storage storage = properties.storage();
        S3Client client = S3Client.builder()
                .endpointOverride(URI.create(storage.endpoint()))
                .region(Region.of(storage.region()))
                .credentialsProvider(StaticCredentialsProvider.create(
                        AwsBasicCredentials.create(storage.accessKey(), storage.secretKey())))
                .serviceConfiguration(S3Configuration.builder()
                        .pathStyleAccessEnabled(true)
                        .build())
                .build();
        if (storage.createBucketOnStartup()) {
            ensureBucket(client, storage.bucket());
        }
        return client;
    }

    @Bean
    S3Presigner s3Presigner(CustomerProperties properties) {
        CustomerProperties.Storage storage = properties.storage();
        return S3Presigner.builder()
                .endpointOverride(URI.create(storage.presignEndpoint()))
                .region(Region.of(storage.region()))
                .credentialsProvider(StaticCredentialsProvider.create(
                        AwsBasicCredentials.create(storage.accessKey(), storage.secretKey())))
                .serviceConfiguration(S3Configuration.builder()
                        .pathStyleAccessEnabled(true)
                        .build())
                .build();
    }

    /** Dev convenience only — production buckets are provisioned by Terraform. */
    private void ensureBucket(S3Client client, String bucket) {
        try {
            client.createBucket(CreateBucketRequest.builder().bucket(bucket).build());
            log.info("Created object storage bucket {}", bucket);
        } catch (BucketAlreadyOwnedByYouException e) {
            log.debug("Bucket {} already exists", bucket);
        } catch (RuntimeException e) {
            log.warn("Could not ensure bucket {} exists: {}", bucket, e.getMessage());
        }
    }
}
