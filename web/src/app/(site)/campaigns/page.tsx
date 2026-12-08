import type { Metadata } from "next";
import { Suspense } from "react";
import { FilterChip } from "@/components/filter-chip";
import { CampaignCard, CampaignGridSkeleton } from "@/components/campaign-card";
import { CATEGORIES, categoryLabel, isCategory, type Category } from "@/lib/campaigns";
import { activeCampaigns } from "@/lib/server/campaigns";

export const metadata: Metadata = {
  title: "Explore causes",
  description: "Verified education and medical needs that are open for donations.",
};

export default function CampaignsPage({ searchParams }: PageProps<"/campaigns">) {
  return (
    <div className="mx-auto max-w-[1240px] px-5 py-12 sm:px-8">
      <h1 className="text-4xl font-bold tracking-[-0.5px]">Explore causes</h1>
      <p className="mt-2 text-base text-muted">
        Every cause here was checked by our team before it went live. Closest to their deadline first.
      </p>
      <Suspense fallback={<CampaignGridSkeleton count={6} />}>
        <FilteredCampaigns searchParams={searchParams} />
      </Suspense>
    </div>
  );
}

async function FilteredCampaigns({ searchParams }: { searchParams: PageProps<"/campaigns">["searchParams"] }) {
  const query = await searchParams;
  const requested = typeof query.category === "string" ? query.category : undefined;
  const category: Category | undefined = isCategory(requested) ? requested : undefined;

  const campaigns = await activeCampaigns().catch(() => null);
  if (!campaigns) {
    return (
      <p role="alert" className="mt-8 text-muted">
        The causes could not be loaded right now. Please refresh the page in a moment.
      </p>
    );
  }
  const shown = category ? campaigns.filter((campaign) => campaign.category === category) : campaigns;
  const present = new Set(campaigns.map((campaign) => campaign.category));

  return (
    <>
      <nav aria-label="Filter by category" className="mt-7 flex flex-wrap gap-2">
        <FilterChip href="/campaigns" label="All" active={!category} />
        {CATEGORIES.filter((c) => present.has(c) || c === category).map((c) => (
          <FilterChip key={c} href={`/campaigns?category=${c}`} label={categoryLabel(c)} active={c === category} />
        ))}
      </nav>
      <p className="mt-6 text-sm text-muted" aria-live="polite">
        {shown.length === 1 ? "1 cause" : `${shown.length} causes`}
        {category ? ` in ${categoryLabel(category)}` : ""}
      </p>
      {shown.length === 0 ? (
        <p className="mt-6 text-muted">No causes are open in this category right now.</p>
      ) : (
        <div className="mt-4 grid grid-cols-[repeat(auto-fill,minmax(280px,1fr))] gap-6">
          {shown.map((campaign) => (
            <CampaignCard key={campaign.id} campaign={campaign} />
          ))}
        </div>
      )}
    </>
  );
}
