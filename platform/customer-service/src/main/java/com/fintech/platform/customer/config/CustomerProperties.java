package com.fintech.platform.customer.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "customer")
public record CustomerProperties(Storage storage) {

    public record Storage(String endpoint, String presignEndpoint, String region, String bucket, String accessKey,
                          String secretKey, boolean createBucketOnStartup,
                          long uploadUrlTtlMinutes, long downloadUrlTtlMinutes) {
    }
}
