import Link from "next/link";
import type { Campaign } from "@/lib/api/types";
import { categoryLabel, categoryPill, daysLeftLabel } from "@/lib/campaigns";
import { imageSource } from "@/lib/images";
import { formatPaise, percentRaised } from "@/lib/money";
import { Picture } from "./picture";
import { Pill, ProgressBar } from "./ui";

export function CampaignPicture({ campaign, className }: { campaign: Campaign; className: string }) {
  const src = imageSource(campaign.imageUrl);
  if (!src) {
    return (
      <div className={`flex items-center justify-center bg-placeholder text-[13px] text-muted ${className}`}>
        {categoryLabel(campaign.category)}
      </div>
    );
  }
  return <Picture src={src} label={categoryLabel(campaign.category)} className={className} />;
}

export function CampaignCard({ campaign }: { campaign: Campaign }) {
  const percent = percentRaised(campaign.raisedAmountMinor, campaign.goalAmountMinor);
  return (
    <Link
      href={`/campaigns/${campaign.id}`}
      className="flex flex-col overflow-hidden rounded-card border border-line bg-white text-ink no-underline transition-shadow hover:text-ink hover:shadow-panel"
    >
      <CampaignPicture campaign={campaign} className="h-[150px] w-full" />
      <div className="flex flex-col gap-2.5 p-5">
        <div className="flex items-center gap-2">
          <Pill className={categoryPill(campaign.category)}>{categoryLabel(campaign.category)}</Pill>
          <span className="text-xs font-semibold text-ok">✓ Verified</span>
        </div>
        <h3 className="text-[19px] leading-snug font-bold">{campaign.title}</h3>
        {campaign.location ? <p className="text-sm text-muted">{campaign.location}</p> : null}
        <ProgressBar percent={percent} label={`${percent}% of the goal raised`} />
        <div className="flex justify-between text-sm">
          <span>
            <strong>{formatPaise(campaign.raisedAmountMinor)}</strong> of {formatPaise(campaign.goalAmountMinor)}
          </span>
          <span className="text-muted">{daysLeftLabel(campaign.endDate)}</span>
        </div>
      </div>
    </Link>
  );
}

export function CampaignGridSkeleton({ count = 3 }: { count?: number }) {
  return (
    <div className="grid grid-cols-[repeat(auto-fill,minmax(280px,1fr))] gap-6" aria-busy="true" aria-label="Loading">
      {Array.from({ length: count }, (_, index) => (
        <div key={index} className="h-[330px] animate-pulse rounded-card border border-line bg-white" />
      ))}
    </div>
  );
}
