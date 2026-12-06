package com.microlift.mediaservice.storage;

import java.time.Duration;
import java.util.Optional;

/**
 * Where the bytes are kept: Amazon S3, or anything that speaks its protocol. Two buckets
 * are used, one for files anyone may see and one for private documents; every method takes
 * which of the two is meant.
 */
public interface ObjectStore {

    /** A link the uploader's browser can send exactly this file to, with this type and size, until it expires. */
    String linkToUpload(boolean isPublic, String key, String contentType, long sizeBytes, Duration validFor);

    /** A link that shows the file to whoever holds it, until it expires. */
    String linkToRead(boolean isPublic, String key, String contentType, Duration validFor);

    /** Stores bytes that reached this service directly. */
    void put(boolean isPublic, String key, String contentType, byte[] content);

    /** The size in bytes of what is stored under the key; empty if nothing is. */
    Optional<Long> sizeOf(boolean isPublic, String key);

    /** The first bytes of a stored object, enough to recognise what kind of file it is. */
    byte[] firstBytes(boolean isPublic, String key, int count);

    void delete(boolean isPublic, String key);
}
