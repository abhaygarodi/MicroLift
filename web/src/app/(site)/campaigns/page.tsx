import type { Metadata } from "next";
import Link from "next/link";
import { Suspense } from "react";
import { FilterChip } from "@/components/filter-chip";
import { CampaignCard, CampaignGridSkeleton } from "@/components/campaign-card";
import { buttonClass } from "@/components/ui";
import { CATEGORIES, categoryLabel, causesHref, isCategory, type Category } from "@/lib/campaigns";
import { firstParam, pageParam } from "@/lib/navigation";
import { CAUSES_PAGE_SIZE, activeCampaigns, campaignSummary } from "@/lib/server/campaigns";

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
  const requested = firstParam(query.category);
  const category: Category | undefined = isCategory(requested) ? requested : undefined;
  const page = pageParam(firstParam(query.page));

  const [campaigns, summary] = await Promise.all([
    activeCampaigns(page, CAUSES_PAGE_SIZE, category).catch(() => null),
    campaignSummary().catch(() => null),
  ]);
  if (!campaigns) {
    return (
      <p role="alert" className="mt-8 text-muted">
        The causes could not be loaded right now. Please refresh the page in a moment.
      </p>
    );
  }
  const shown = campaigns.items ?? [];
  const total = campaigns.totalItems ?? 0;
  const totalPages = campaigns.totalPages ?? 0;
  const open = summary?.openByCategory ?? {};
  const listHref = (target: number) => causesHref(category, target);

  return (
    <>
      <nav aria-label="Filter by category" className="mt-7 flex flex-wrap gap-2">
        <FilterChip href="/campaigns" label="All" active={!category} />
        {CATEGORIES.filter((c) => (open[c] ?? 0) > 0 || c === category).map((c) => (
          <FilterChip key={c} href={causesHref(c, 0)} label={categoryLabel(c)} active={c === category} />
        ))}
      </nav>
      <p className="mt-6 text-sm text-muted" aria-live="polite">
        {total === 1 ? "1 cause" : `${total} causes`}
        {category ? ` in ${categoryLabel(category)}` : ""}
      </p>
      {shown.length === 0 ? (
        total > 0 ? (
          <p className="mt-6 text-muted">
            There are no causes on this page.{" "}
            <Link href={listHref(0)} className="font-semibold text-brand underline">
              Back to the first page
            </Link>
          </p>
        ) : (
          <p className="mt-6 text-muted">No causes are open in this category right now.</p>
        )
      ) : (
        <div className="mt-4 grid grid-cols-[repeat(auto-fill,minmax(280px,1fr))] gap-6">
          {shown.map((campaign) => (
            <CampaignCard key={campaign.id} campaign={campaign} />
          ))}
        </div>
      )}
      {totalPages > 1 && shown.length > 0 ? (
        <nav aria-label="Pages of causes" className="mt-8 flex flex-wrap items-center justify-between gap-3">
          <span className="text-sm text-muted">
            Page {page + 1} of {totalPages}
          </span>
          <span className="flex gap-2.5">
            {page > 0 ? (
              <Link href={listHref(page - 1)} className={buttonClass("secondary")}>
                Previous
              </Link>
            ) : null}
            {page + 1 < totalPages ? (
              <Link href={listHref(page + 1)} className={buttonClass("secondary")}>
                Next
              </Link>
            ) : null}
          </span>
        </nav>
      ) : null}
    </>
  );
}
