package com.microlift.mediaservice.storage;

import java.time.Duration;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

/** Object storage over the S3 protocol: Amazon S3 when deployed, a compatible store on a developer's machine. */
public class S3ObjectStore implements ObjectStore {

    private static final Logger log = LoggerFactory.getLogger(S3ObjectStore.class);
    private static final int NOT_FOUND = 404;

    private final S3Client s3;
    private final S3Presigner presigner;
    private final StorageProperties properties;

    public S3ObjectStore(S3Client s3, S3Presigner presigner, StorageProperties properties) {
        this.s3 = s3;
        this.presigner = presigner;
        this.properties = properties;
    }

    /** Creates the two buckets if they are missing. Only where the configuration asks for it. */
    public void createMissingBuckets() {
        for (String bucket : new String[] {properties.publicBucket(), properties.privateBucket()}) {
            try {
                s3.headBucket(request -> request.bucket(bucket));
            } catch (S3Exception missing) {
                if (missing.statusCode() != NOT_FOUND) {
                    throw missing;
                }
                s3.createBucket(request -> request.bucket(bucket));
                log.info("Created storage bucket {}", bucket);
            }
        }
    }

    /**
     * The type and the size are part of what is signed, so the link accepts exactly the file
     * that was announced and nothing bigger.
     */
    @Override
    public String linkToUpload(boolean isPublic, String key, String contentType, long sizeBytes, Duration validFor) {
        PutObjectRequest put = PutObjectRequest.builder().bucket(properties.bucket(isPublic)).key(key)
                .contentType(contentType).contentLength(sizeBytes).build();
        return presigner.presignPutObject(request -> request.signatureDuration(validFor).putObjectRequest(put))
                .url().toString();
    }

    @Override
    public String linkToRead(boolean isPublic, String key, String contentType, Duration validFor) {
        GetObjectRequest get = GetObjectRequest.builder().bucket(properties.bucket(isPublic)).key(key)
                .responseContentType(contentType).responseContentDisposition("inline").build();
        return presigner.presignGetObject(request -> request.signatureDuration(validFor).getObjectRequest(get))
                .url().toString();
    }

    @Override
    public void put(boolean isPublic, String key, String contentType, byte[] content) {
        s3.putObject(request -> request.bucket(properties.bucket(isPublic)).key(key).contentType(contentType),
                RequestBody.fromBytes(content));
    }

    @Override
    public Optional<Long> sizeOf(boolean isPublic, String key) {
        try {
            return Optional.of(s3.headObject(request -> request.bucket(properties.bucket(isPublic)).key(key))
                    .contentLength());
        } catch (S3Exception e) {
            if (e.statusCode() == NOT_FOUND) {
                return Optional.empty();
            }
            throw e;
        }
    }

    @Override
    public byte[] firstBytes(boolean isPublic, String key, int count) {
        return s3.getObjectAsBytes(request -> request.bucket(properties.bucket(isPublic)).key(key)
                .range("bytes=0-" + (count - 1))).asByteArray();
    }

    @Override
    public void delete(boolean isPublic, String key) {
        s3.deleteObject(request -> request.bucket(properties.bucket(isPublic)).key(key));
    }
}
