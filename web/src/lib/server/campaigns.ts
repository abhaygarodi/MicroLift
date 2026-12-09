import "server-only";
import { cache } from "react";
import type { Campaign, CampaignPage, CampaignSummary } from "@/lib/api/types";
import type { Category } from "@/lib/campaigns";
import { ApiUnavailable, publicApi } from "./api";

// Wrapped in cache() so the parts of one page that ask for the same list share one call.

/** How many causes a page of the causes list shows. */
export const CAUSES_PAGE_SIZE = 12;

/**
 * A page of the campaigns open for donations, most urgent first: ending soonest, then closest
 * to the goal. The campaign service orders them; the page starts at 0.
 */
export const activeCampaigns = cache(async (page: number, size: number, category?: Category): Promise<CampaignPage> => {
  const { data, response } = await publicApi().GET("/api/v1/campaigns/active", {
    params: { query: { page, size, category } },
  });
  if (!data) throw new ApiUnavailable("Campaigns", response.status);
  return data;
});

/** Figures for the whole platform, and which categories have open campaigns. */
export const campaignSummary = cache(async (): Promise<CampaignSummary> => {
  const { data, response } = await publicApi().GET("/api/v1/campaigns/summary");
  if (!data) throw new ApiUnavailable("Campaigns", response.status);
  return data;
});

/** A public campaign, or null if there is none with this ID that anyone may see. */
export const publicCampaign = cache(async (id: number): Promise<Campaign | null> => {
  const { data, response } = await publicApi().GET("/api/v1/campaigns/{id}", { params: { path: { id } } });
  if (response.status === 404 || response.status === 403 || response.status === 400) return null;
  if (!data) throw new ApiUnavailable("The campaign", response.status);
  return data;
});

/** Totals for the platform band of the home page. */
export async function platformTotals(): Promise<{ raisedPaise: number; fullyFunded: number; open: number }> {
  const summary = await campaignSummary();
  return {
    raisedPaise: summary.raisedAmountMinor ?? 0,
    fullyFunded: summary.fullyFundedCampaigns ?? 0,
    open: summary.openCampaigns ?? 0,
  };
}
