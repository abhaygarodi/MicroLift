import "server-only";
import { cache } from "react";
import type { Campaign } from "@/lib/api/types";
import { daysLeft } from "@/lib/campaigns";
import { ApiUnavailable, publicApi } from "./api";

// Wrapped in cache() so the parts of one page that need the same list share one call.

/** Campaigns open for donations, most urgent first: ending soonest, then closest to the goal. */
export const activeCampaigns = cache(async (): Promise<Campaign[]> => {
  const { data, response } = await publicApi().GET("/api/campaigns/active");
  if (!data) throw new ApiUnavailable("Campaigns", response.status);
  return [...data].sort(byUrgency);
});

export const completedCampaigns = cache(async (): Promise<Campaign[]> => {
  const { data, response } = await publicApi().GET("/api/campaigns/completed");
  if (!data) throw new ApiUnavailable("Campaigns", response.status);
  return data;
});

/** A public campaign, or null if there is none with this ID that anyone may see. */
export const publicCampaign = cache(async (id: number): Promise<Campaign | null> => {
  const { data, response } = await publicApi().GET("/api/campaigns/{id}", { params: { path: { id } } });
  if (response.status === 404 || response.status === 403 || response.status === 400) return null;
  if (!data) throw new ApiUnavailable("The campaign", response.status);
  return data;
});

function remainingShare(campaign: Campaign): number {
  const goal = campaign.goalAmountMinor ?? 0;
  return goal > 0 ? 1 - (campaign.raisedAmountMinor ?? 0) / goal : 1;
}

function byUrgency(a: Campaign, b: Campaign): number {
  const daysA = daysLeft(a.endDate) ?? Number.MAX_SAFE_INTEGER;
  const daysB = daysLeft(b.endDate) ?? Number.MAX_SAFE_INTEGER;
  if (daysA !== daysB) return daysA - daysB;
  return remainingShare(a) - remainingShare(b);
}

/** Totals for the platform band of the home page, from the public campaign lists. */
export async function platformTotals(): Promise<{ raisedPaise: number; fullyFunded: number; open: number }> {
  const [active, completed] = await Promise.all([activeCampaigns(), completedCampaigns()]);
  const raisedPaise = [...active, ...completed].reduce((sum, c) => sum + (c.raisedAmountMinor ?? 0), 0);
  return { raisedPaise, fullyFunded: completed.length, open: active.length };
}
