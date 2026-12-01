package com.microlift.campaignservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.microlift.campaignservice.entity.Campaign;
import com.microlift.campaignservice.entity.Document;
import com.microlift.campaignservice.repository.CampaignRepository;
import com.microlift.campaignservice.support.IntegrationTestBase;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The application only starts if Flyway builds the schema from nothing and Hibernate then
 * accepts it ({@code ddl-auto=validate}), so a loaded context is the main assertion here.
 */
class SchemaMigrationIT extends IntegrationTestBase {

    @Autowired
    private CampaignRepository campaigns;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void migrationsBuildTheSchemaFromEmpty() {
        Integer applied = jdbc.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE success = 1", Integer.class);

        assertThat(applied).isGreaterThanOrEqualTo(1);
    }

    @Test
    void aNewCampaignStartsPendingWithNothingRaised() {
        Campaign saved = campaigns.save(campaign("School fees"));

        Campaign found = campaigns.findById(saved.getId()).orElseThrow();
        assertThat(found.getStatus()).isEqualTo(Campaign.Status.PENDING);
        assertThat(found.getRaisedAmount()).isZero();
        assertThat(found.getCreatedAt()).isNotNull();
        assertThat(campaigns.findByStatus(Campaign.Status.PENDING)).extracting(Campaign::getId).contains(saved.getId());
    }

    @Test
    void documentsAreStoredWithTheirCampaign() {
        Campaign campaign = campaign("Hospital bill");
        campaign.getDocuments().add(Document.builder()
                .url("http://localhost/files/report.pdf").type("MEDICAL_REPORT")
                .status(Document.Status.PENDING).campaign(campaign).build());

        Campaign saved = campaigns.save(campaign);

        Campaign found = campaigns.findById(saved.getId()).orElseThrow();
        assertThat(found.getDocuments()).hasSize(1);
        assertThat(found.getDocuments().get(0).getType()).isEqualTo("MEDICAL_REPORT");
    }

    @Test
    void theDatabaseRejectsAnUnknownStatus() {
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO campaigns (title, status) VALUES ('Bad', 'ARCHIVED')"))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("ck_campaigns_status");
    }

    private static Campaign campaign(String title) {
        return Campaign.builder()
                .title(title).description("Test campaign").category(Campaign.Category.EDUCATION)
                .goalAmount(40000.0).location("Pune").endDate(LocalDate.now().plusDays(30))
                .beneficiaryId(newUserId()).build();
    }
}
