package com.microlift.campaignservice.dto;

import com.microlift.campaignservice.entity.Campaign;
import com.microlift.campaignservice.repository.CampaignTotals;
import com.microlift.common.money.Paise;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The figures for the whole platform that the home page shows, without listing every campaign.
 *
 * @param openCampaigns campaigns open for donations
 * @param fullyFundedCampaigns campaigns that reached their goal
 * @param raisedAmountMinor what open and fully funded campaigns raised together, in paise
 * @param currency always INR
 * @param openByCategory open campaigns per category; a category without any is left out
 */
@Schema(description = "Figures for the whole platform")
public record CampaignSummary(long openCampaigns, long fullyFundedCampaigns, long raisedAmountMinor,
        String currency, Map<String, Long> openByCategory) {

    public static CampaignSummary from(List<CampaignTotals> totals) {
        long open = 0;
        long funded = 0;
        long raised = 0;
        Map<Campaign.Category, Long> byCategory = new EnumMap<>(Campaign.Category.class);
        for (CampaignTotals row : totals) {
            raised += row.raisedMinor();
            if (row.status() == Campaign.Status.ACTIVE) {
                open += row.campaigns();
                if (row.category() != null) {
                    byCategory.merge(row.category(), row.campaigns(), Long::sum);
                }
            } else if (row.status() == Campaign.Status.COMPLETED) {
                funded += row.campaigns();
            }
        }
        Map<String, Long> named = new LinkedHashMap<>();
        byCategory.forEach((category, count) -> named.put(category.name(), count));
        return new CampaignSummary(open, funded, raised, Paise.CURRENCY, named);
    }
}
