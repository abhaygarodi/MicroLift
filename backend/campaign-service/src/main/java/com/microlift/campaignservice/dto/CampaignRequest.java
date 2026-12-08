package com.microlift.campaignservice.dto;

import com.microlift.campaignservice.entity.Campaign;
import jakarta.validation.constraints.FutureOrPresent;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import lombok.Data;

@Data
public class CampaignRequest {

    @NotBlank(message = "Title is required")
    @Size(max = 255, message = "Title is too long")
    private String title;

    @NotBlank(message = "Description is required")
    @Size(max = 10000, message = "Description is too long")
    private String description;

    @NotNull(message = "Category is required")
    private Campaign.Category category;

    /** The goal in paise (100 paise = 1 rupee). */
    @NotNull(message = "Goal amount is required")
    @Positive(message = "Goal amount must be greater than zero")
    private Long goalAmountMinor;

    @Size(max = 255, message = "Location is too long")
    private String location;

    @Size(max = 2048, message = "Image address is too long")
    private String imageUrl;

    @NotNull(message = "End date is required")
    @FutureOrPresent(message = "End date cannot be in the past")
    private LocalDate endDate;

    @NotNull(message = "Beneficiary is required")
    @Positive(message = "Beneficiary is not valid")
    private Long beneficiaryId;

    @Size(max = 20, message = "Too many documents")
    private List<@NotBlank @Size(max = 1024) String> documentUrls;
}
