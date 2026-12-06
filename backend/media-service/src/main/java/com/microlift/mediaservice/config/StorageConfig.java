package com.microlift.mediaservice.config;

import com.microlift.mediaservice.storage.S3ObjectStore;
import com.microlift.mediaservice.storage.StorageProperties;
import java.net.URI;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.checksums.ResponseChecksumValidation;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3ClientBuilder;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

/**
 * Connects to object storage. Two clients are built from the same settings: one that this
 * service calls the store with, and one that only signs links. They can point at different
 * addresses, because inside a container network the store has another name than the one a
 * browser must use, and a link is valid only for the address it was signed for.
 */
@Configuration
@EnableConfigurationProperties(StorageProperties.class)
public class StorageConfig {

    @Bean(destroyMethod = "close")
    public S3Client s3Client(StorageProperties properties) {
        S3ClientBuilder builder = S3Client.builder()
                .region(Region.of(properties.region()))
                .credentialsProvider(credentials(properties))
                .forcePathStyle(properties.pathStyle())
                // Checksums beyond what S3 requires are not understood by every compatible store.
                .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
                .responseChecksumValidation(ResponseChecksumValidation.WHEN_REQUIRED);
        if (hasText(properties.endpoint())) {
            builder.endpointOverride(URI.create(properties.endpoint()));
        }
        return builder.build();
    }

    @Bean(destroyMethod = "close")
    public S3Presigner s3Presigner(StorageProperties properties) {
        S3Presigner.Builder builder = S3Presigner.builder()
                .region(Region.of(properties.region()))
                .credentialsProvider(credentials(properties))
                .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(properties.pathStyle()).build());
        String address = hasText(properties.publicEndpoint()) ? properties.publicEndpoint() : properties.endpoint();
        if (hasText(address)) {
            builder.endpointOverride(URI.create(address));
        }
        return builder.build();
    }

    @Bean
    public S3ObjectStore objectStore(S3Client s3, S3Presigner presigner, StorageProperties properties) {
        S3ObjectStore store = new S3ObjectStore(s3, presigner, properties);
        if (properties.createBuckets()) {
            store.createMissingBuckets();
        }
        return store;
    }

    private static AwsCredentialsProvider credentials(StorageProperties properties) {
        if (hasText(properties.accessKey()) && hasText(properties.secretKey())) {
            return StaticCredentialsProvider.create(
                    AwsBasicCredentials.create(properties.accessKey(), properties.secretKey()));
        }
        // No key pair configured: the role the platform gives this service (in AWS, its IAM role).
        return DefaultCredentialsProvider.builder().build();
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
