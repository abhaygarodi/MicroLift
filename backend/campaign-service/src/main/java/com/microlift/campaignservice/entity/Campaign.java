package com.microlift.campaignservice.entity;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;
import org.hibernate.annotations.BatchSize;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "campaigns")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Campaign {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(length = 255)
    private String title;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(length = 255)
    private Category category;

    /** The amount to raise, in paise. */
    private Long goalAmountMinor;

    /**
     * What donations have brought in so far, in paise. It is changed only by applying
     * donation events (see ContributionService), never by setting it here.
     */
    @Column(nullable = false, updatable = false)
    private long raisedAmountMinor;

    private String location;

    @Column(columnDefinition = "TEXT")
    private String imageUrl;

    private LocalDate endDate;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(length = 50)
    private Status status;

    private Long beneficiaryId; // Decoupled from User entity

    // Responses are built after the transaction has ended, so the documents are loaded with the
    // campaign: for up to 100 campaigns of a list in one query (by their IDs, which also works for a
    // page of a list), instead of one query per campaign. 100 is the largest page (PageResponse).
    @OneToMany(mappedBy = "campaign", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.EAGER)
    @BatchSize(size = 100)
    @Builder.Default
    @ToString.Exclude
    private List<Document> documents = new ArrayList<>();

    private LocalDateTime createdAt;

    /** Guards against two administrators changing the same campaign at once. */
    @Version
    private long version;

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
        if (status == null) {
            status = Status.PENDING;
        }
    }

    /** Whether the campaign can take a donation today. */
    public boolean isOpenForDonations(LocalDate today) {
        return status == Status.ACTIVE && (endDate == null || !endDate.isBefore(today));
    }

    public enum Category {
        EDUCATION, MEDICAL, EMERGENCY, ENVIRONMENT
    }

    public enum Status {
        PENDING, ACTIVE, COMPLETED, REJECTED
    }
}
