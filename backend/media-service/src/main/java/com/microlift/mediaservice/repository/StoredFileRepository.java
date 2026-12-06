package com.microlift.mediaservice.repository;

import com.microlift.mediaservice.entity.StoredFile;
import java.time.Instant;
import java.util.List;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;

public interface StoredFileRepository extends JpaRepository<StoredFile, String> {

    /** Uploads that were announced before the given moment and never finished. */
    List<StoredFile> findByStatusAndCreatedAtBeforeOrderByCreatedAtAsc(StoredFile.Status status, Instant before, Limit limit);

    long countByOwnerIdAndStatus(Long ownerId, StoredFile.Status status);
}
