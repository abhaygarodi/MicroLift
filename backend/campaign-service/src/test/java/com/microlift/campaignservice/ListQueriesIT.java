package com.microlift.campaignservice;

import static org.assertj.core.api.Assertions.assertThat;

import com.microlift.campaignservice.support.IntegrationTestBase;
import jakarta.persistence.EntityManagerFactory;
import java.util.List;
import java.util.Map;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/**
 * A list of campaigns is read with the same few queries however long it is. Before this was
 * checked, every campaign in a list cost one more query for its documents (about 100 queries
 * and close to a second for the home page with 100 open campaigns).
 */
class ListQueriesIT extends IntegrationTestBase {

    private static final int CAMPAIGNS = 4;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    private Statistics statistics;

    @BeforeEach
    void countQueries() {
        statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.setStatisticsEnabled(true);
    }

    @AfterEach
    void stopCounting() {
        statistics.setStatisticsEnabled(false);
    }

    @Test
    void theOpenCampaignsAreReadInTwoQueries() {
        long owner = newUserId();
        for (int i = 0; i < CAMPAIGNS; i++) {
            createActiveCampaignWithADocument("Open " + i, owner);
        }

        statistics.clear();
        ResponseEntity<List<Map<String, Object>>> active = getList("/api/campaigns/active", null);

        assertThat(active.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(active.getBody()).filteredOn(campaign -> String.valueOf(campaign.get("title")).startsWith("Open "))
                .hasSizeGreaterThanOrEqualTo(CAMPAIGNS);
        // One query for the campaigns and one for all their documents.
        assertThat(statistics.getPrepareStatementCount()).isLessThanOrEqualTo(2);
    }

    @Test
    void aBeneficiarysCampaignsComeWithTheirDocumentsInTwoQueries() {
        long owner = newUserId();
        for (int i = 0; i < CAMPAIGNS; i++) {
            createActiveCampaignWithADocument("Mine " + i, owner);
        }

        statistics.clear();
        ResponseEntity<List<Map<String, Object>>> mine = getList("/api/campaigns/beneficiary/" + owner,
                beneficiary(owner));

        assertThat(mine.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(mine.getBody()).hasSize(CAMPAIGNS)
                .allSatisfy(campaign -> assertThat((List<?>) campaign.get("documents")).hasSize(1));
        assertThat(statistics.getPrepareStatementCount()).isLessThanOrEqualTo(2);
    }

    private void createActiveCampaignWithADocument(String title, long owner) {
        Map<String, Object> request = validCampaign(title, owner);
        request.put("documentUrls", List.of(documentOf(owner)));
        Object id = post("/api/campaigns", request, beneficiary(owner)).getBody().get("id");
        post("/api/campaigns/" + id + "/verify?status=ACTIVE", null, ADMIN);
    }
}
