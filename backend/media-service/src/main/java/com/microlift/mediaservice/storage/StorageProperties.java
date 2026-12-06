package com.microlift.mediaservice.storage;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Where object storage is and how to sign in to it.
 *
 * @param endpoint       how this service reaches the store; empty for Amazon S3 itself
 * @param publicEndpoint how a browser reaches it (links are signed for this address);
 *                       empty means the same as {@code endpoint}
 * @param accessKey      with {@code secretKey}, a fixed key pair; both empty means the
 *                       credentials the platform provides (an IAM role in AWS)
 * @param pathStyle      address buckets as {@code host/bucket}, which stores other than S3 need
 * @param publicBucket   files anyone may see
 * @param privateBucket  identity and verification documents
 * @param createBuckets  create missing buckets at start; for a developer's machine and tests only
 * @param publicCdnUrl   if set, public files are served from this address instead of signed links
 */
@ConfigurationProperties("microlift.media.storage")
public record StorageProperties(String endpoint, String publicEndpoint, String region, String accessKey,
        String secretKey, boolean pathStyle, String publicBucket, String privateBucket, boolean createBuckets,
        String publicCdnUrl) {

    public String bucket(boolean isPublic) {
        return isPublic ? publicBucket : privateBucket;
    }
}
