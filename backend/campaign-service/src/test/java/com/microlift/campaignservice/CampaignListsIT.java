package com.microlift.campaignservice;

import static org.assertj.core.api.Assertions.assertThat;

import com.microlift.campaignservice.support.IntegrationTestBase;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

/** The public lists come a page at a time, in the order the site shows them. */
class CampaignListsIT extends IntegrationTestBase {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void openCampaignsComeMostUrgentFirst() {
        long owner = newUserId();
        Object later = createOpen("Ends in three days, nothing raised", owner, 3, "EDUCATION");
        Object soonest = createOpen("Ends in two days", owner, 2, "EDUCATION");
        Object closer = createOpen("Ends in three days, half raised", owner, 3, "EDUCATION");
        raise(closer, 2_000_000);

        List<Object> order = idsOnAllPages("/api/v1/campaigns/active", null).stream()
                .filter(id -> List.of(later, soonest, closer).contains(id)).toList();

        // Ending soonest first; of two that end the same day, the one closer to its goal.
        assertThat(order).containsExactly(soonest, closer, later);
    }

    @Test
    void aCategoryListsOnlyItsOwnCampaigns() {
        long owner = newUserId();
        Object mine = createOpen("Clean the lake", owner, 20, "ENVIRONMENT");

        List<Map<String, Object>> environment = allPages("/api/v1/campaigns/active?category=ENVIRONMENT", null);

        assertThat(environment).extracting(campaign -> campaign.get("category")).containsOnly("ENVIRONMENT");
        assertThat(environment).extracting(campaign -> campaign.get("id")).contains(mine);
    }

    @Test
    void aPageSaysWhereItIsInTheWholeList() {
        long owner = newUserId();
        createOpen("Paging one", owner, 10, "MEDICAL");
        createOpen("Paging two", owner, 11, "MEDICAL");

        Map<String, Object> first = get("/api/v1/campaigns/active?size=1", null).getBody();
        long total = ((Number) first.get("totalItems")).longValue();

        assertThat(total).isGreaterThanOrEqualTo(2);
        assertThat(first).containsEntry("page", 0).containsEntry("size", 1)
                .containsEntry("totalPages", (int) total);
        assertThat((List<?>) first.get("items")).hasSize(1);
        assertThat((List<?>) get("/api/v1/campaigns/active?size=1&page=" + total, null).getBody().get("items")).isEmpty();
        // Without parameters: the first page of 20.
        assertThat(get("/api/v1/campaigns/active", null).getBody()).containsEntry("page", 0).containsEntry("size", 20);
    }

    @Test
    void aPageOutsideTheLimitsIsRefused() {
        for (String query : List.of("page=-1", "size=0", "size=101", "category=GARDENING", "page=first")) {
            assertThat(get("/api/v1/campaigns/active?" + query, null).getStatusCode()).as(query)
                    .isEqualTo(HttpStatus.BAD_REQUEST);
        }
        assertThat(get("/api/v1/campaigns/completed?size=101", null).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void theSummaryAgreesWithTheLists() {
        long owner = newUserId();
        raise(createOpen("Counted in the summary", owner, 15, "EMERGENCY"), 150_000);

        Map<String, Object> summary = get("/api/v1/campaigns/summary", null).getBody();
        List<Map<String, Object>> open = allPages("/api/v1/campaigns/active", null);
        List<Map<String, Object>> funded = allPages("/api/v1/campaigns/completed", null);

        assertThat(summary).containsEntry("openCampaigns", open.size())
                .containsEntry("fullyFundedCampaigns", funded.size())
                .containsEntry("currency", "INR");
        long raised = 0;
        for (Map<String, Object> campaign : open) {
            raised += ((Number) campaign.get("raisedAmountMinor")).longValue();
        }
        for (Map<String, Object> campaign : funded) {
            raised += ((Number) campaign.get("raisedAmountMinor")).longValue();
        }
        assertThat(((Number) summary.get("raisedAmountMinor")).longValue()).isEqualTo(raised);
        @SuppressWarnings("unchecked")
        Map<String, Number> byCategory = (Map<String, Number>) summary.get("openByCategory");
        assertThat(byCategory.values().stream().mapToLong(Number::longValue).sum()).isEqualTo(open.size());
        assertThat(byCategory.get("EMERGENCY").longValue())
                .isEqualTo(open.stream().filter(campaign -> "EMERGENCY".equals(campaign.get("category"))).count());
    }

    @Test
    void payoutsCanBePreparedOnlyFromCampaignsThatRaisedMoney() {
        long owner = newUserId();
        Object withMoney = createOpen("Zebra crossing fund", owner, 30, "EDUCATION");
        Object alsoWithMoney = createOpen("Antelope reserve fund", owner, 30, "ENVIRONMENT");
        Object without = createOpen("Has none", owner, 30, "EDUCATION");
        raise(withMoney, 100_000);
        raise(alsoWithMoney, 50_000);

        ResponseEntity<List<Map<String, Object>>> payable = getList("/api/v1/campaigns/payable", ADMIN);

        assertThat(payable.getStatusCode()).isEqualTo(HttpStatus.OK);
        List<Object> ids = payable.getBody().stream().map(campaign -> campaign.get("id")).toList();
        // By title.
        assertThat(ids).containsSubsequence(alsoWithMoney, withMoney).doesNotContain(without);
        assertThat(payable.getBody()).allSatisfy(campaign -> {
            assertThat(campaign.get("status")).isIn("ACTIVE", "COMPLETED");
            assertThat(((Number) campaign.get("raisedAmountMinor")).longValue()).isPositive();
            assertThat((List<?>) campaign.get("documents")).isEmpty();
        });
    }

    private Object createOpen(String title, long owner, int daysLeft, String category) {
        Map<String, Object> request = validCampaign(title, owner);
        request.put("endDate", LocalDate.now().plusDays(daysLeft).toString());
        request.put("category", category);
        Object id = post("/api/v1/campaigns", request, beneficiary(owner)).getBody().get("id");
        assertThat(post("/api/v1/campaigns/" + id + "/verify?status=ACTIVE", null, ADMIN).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        return id;
    }

    /**
     * Sets what a campaign raised as if donations had arrived. They normally come as events, and
     * the entity does not write this column at all, so it is set in SQL.
     */
    private void raise(Object id, long amountMinor) {
        assertThat(jdbc.update("UPDATE campaigns SET raised_amount_minor = ? WHERE id = ?", amountMinor,
                ((Number) id).longValue())).isEqualTo(1);
    }
}
