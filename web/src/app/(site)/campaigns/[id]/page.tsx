import type { Metadata } from "next";
import Link from "next/link";
import { notFound } from "next/navigation";
import { Suspense } from "react";
import { CampaignPicture } from "@/components/campaign-card";
import { Card, Pill, ProgressBar } from "@/components/ui";
import { categoryLabel, categoryPill, daysLeft, formatDate } from "@/lib/campaigns";
import { formatPaise, percentRaised } from "@/lib/money";
import { currentUser } from "@/lib/server/api";
import { publicCampaign } from "@/lib/server/campaigns";
import { DonatePanel } from "./donate-panel";

/** Parses the [id] of the address; null for anything that is not a campaign ID. */
function campaignIdOf(id: string): number | null {
  const value = Number(id);
  return /^\d+$/.test(id) && Number.isSafeInteger(value) && value > 0 ? value : null;
}

export async function generateMetadata({ params }: PageProps<"/campaigns/[id]">): Promise<Metadata> {
  const campaignId = campaignIdOf((await params).id);
  const campaign = campaignId ? await publicCampaign(campaignId).catch(() => null) : null;
  if (!campaign?.title) return { title: "Cause" };
  const description = (campaign.description ?? "").replace(/\s+/g, " ").trim().slice(0, 160);
  return {
    title: campaign.title,
    description,
    openGraph: { title: campaign.title, description, type: "website" },
  };
}

export default function CampaignPage({ params }: PageProps<"/campaigns/[id]">) {
  return (
    <Suspense fallback={<DetailSkeleton />}>
      <CampaignDetail params={params} />
    </Suspense>
  );
}

async function CampaignDetail({ params }: { params: PageProps<"/campaigns/[id]">["params"] }) {
  const campaignId = campaignIdOf((await params).id);
  if (!campaignId) notFound();

  const [campaign, user] = await Promise.all([publicCampaign(campaignId), currentUser()]);
  if (!campaign) notFound();

  const percent = percentRaised(campaign.raisedAmountMinor, campaign.goalAmountMinor);
  const days = daysLeft(campaign.endDate);
  const open = campaign.status === "ACTIVE" && (days === null || days >= 0);
  const category = categoryLabel(campaign.category);

  return (
    <div className="mx-auto max-w-[1240px] px-5 pt-6 pb-16 sm:px-8">
      <nav aria-label="Breadcrumb" className="text-sm text-muted">
        <Link href="/campaigns">Causes</Link> /{" "}
        <Link href={`/campaigns?category=${campaign.category}`}>{category}</Link> /{" "}
        <span aria-current="page">{campaign.title}</span>
      </nav>

      <div className="mt-6 flex flex-wrap items-start gap-10">
        <div className="flex min-w-0 flex-[999_1_600px] flex-col gap-7">
          <CampaignPicture campaign={campaign} className="h-[260px] w-full rounded-panel sm:h-[360px]" />
          <div>
            <div className="flex flex-wrap gap-2">
              <Pill className={`${categoryPill(campaign.category)} px-3 text-[13px]`}>{category}</Pill>
              {campaign.status === "ACTIVE" || campaign.status === "COMPLETED" ? (
                <Pill className="bg-ok-soft px-3 text-[13px] text-ok-ink">✓ Verified by our team</Pill>
              ) : null}
              {campaign.status === "COMPLETED" ? (
                <Pill className="bg-brand-soft px-3 text-[13px] text-brand-dark">Goal reached</Pill>
              ) : null}
            </div>
            <h1 className="mt-3.5 text-3xl leading-tight font-bold tracking-[-0.8px] sm:text-[40px]">
              {campaign.title}
            </h1>
            <p className="mt-2.5 text-[15px] text-muted">
              {[campaign.location, campaign.createdAt ? `Started ${formatDate(campaign.createdAt)}` : null]
                .filter(Boolean)
                .join(" · ")}
            </p>
          </div>
          <Card className="p-7">
            <h2 className="mb-3 text-[22px] font-bold">The need</h2>
            <p className="text-base leading-[1.7] whitespace-pre-line text-body">{campaign.description}</p>
          </Card>
          <Card className="p-7">
            <h2 className="mb-3 text-[22px] font-bold">Checked before going live</h2>
            <p className="text-[15px] leading-relaxed text-body">
              The beneficiary&apos;s identity and the documents behind this need were reviewed by a MicroLift
              administrator before donations opened. The documents stay private to the beneficiary and our team.
            </p>
          </Card>
        </div>

        <aside
          aria-label="Donate"
          className="flex min-w-0 flex-[1_1_360px] flex-col gap-[18px] rounded-panel border border-line bg-white p-7 shadow-panel lg:sticky lg:top-6"
        >
          <div>
            <div className="font-display text-[32px] font-bold">{formatPaise(campaign.raisedAmountMinor)}</div>
            <div className="text-[15px] text-muted">raised of {formatPaise(campaign.goalAmountMinor)} goal</div>
          </div>
          <ProgressBar thick percent={percent} label={`${percent}% of the goal raised`} />
          <div className="grid grid-cols-2 gap-2 text-center text-[13px] text-muted">
            <div>
              <strong className="block text-lg text-ink">{percent}%</strong>of the goal
            </div>
            <div>
              <strong className="block text-lg text-ink">{days === null ? "—" : Math.max(days, 0)}</strong>
              {days === 1 ? "day left" : "days left"}
            </div>
          </div>
          {open ? (
            <DonatePanel
              campaignId={campaignId}
              campaignTitle={campaign.title ?? "MicroLift campaign"}
              donor={user ? { name: user.fullName, email: user.email } : null}
              ownCampaign={user !== null && user.id === campaign.beneficiaryId}
            />
          ) : (
            <p className="rounded-control bg-page px-4 py-3 text-sm text-body">
              This campaign is no longer taking donations. Thank you to everyone who gave.
            </p>
          )}
        </aside>
      </div>
    </div>
  );
}

function DetailSkeleton() {
  return (
    <div
      className="mx-auto flex max-w-[1240px] flex-wrap gap-10 px-5 py-10 sm:px-8"
      aria-busy="true"
      aria-label="Loading"
    >
      <div className="h-[360px] flex-[999_1_600px] animate-pulse rounded-panel bg-white" />
      <div className="h-[520px] flex-[1_1_360px] animate-pulse rounded-panel bg-white" />
    </div>
  );
}
