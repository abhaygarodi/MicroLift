package com.microlift.mediaservice.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** One uploaded file: whose it is, what it is for, and where its bytes are kept. */
@Entity
@Table(name = "files")
@Getter
@NoArgsConstructor
public class StoredFile {

    @Id
    @Column(length = 36)
    private String id;

    @Column(nullable = false, updatable = false)
    private Long ownerId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, updatable = false, length = 32)
    private Purpose purpose;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 16)
    private Status status;

    @Column(nullable = false, updatable = false, length = 100)
    private String contentType;

    @Column(nullable = false, updatable = false)
    private long sizeBytes;

    @Column(nullable = false, updatable = false, length = 200)
    private String objectKey;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    private Instant completedAt;

    public StoredFile(String id, Long ownerId, Purpose purpose, String contentType, long sizeBytes, String objectKey,
            Instant createdAt) {
        this.id = id;
        this.ownerId = ownerId;
        this.purpose = purpose;
        this.status = Status.PENDING;
        this.contentType = contentType;
        this.sizeBytes = sizeBytes;
        this.objectKey = objectKey;
        this.createdAt = createdAt;
    }

    /** The bytes have arrived and are what the uploader said they were. */
    public void ready(Instant now) {
        this.status = Status.READY;
        this.completedAt = now;
    }

    public boolean isReady() {
        return status == Status.READY;
    }

    /**
     * What a file is for, which decides who may read it. A campaign image is public. A KYC
     * document (proof of identity) and a campaign document (proof of the need) are private:
     * only their owner and administrators can open them.
     */
    public enum Purpose {
        CAMPAIGN_IMAGE(true),
        KYC_DOCUMENT(false),
        CAMPAIGN_DOCUMENT(false);

        private final boolean open;

        Purpose(boolean open) {
            this.open = open;
        }

        public boolean isPublic() {
            return open;
        }
    }

    /** PENDING: a place is reserved and the bytes are awaited. READY: the file can be used. */
    public enum Status {
        PENDING,
        READY
    }
}
