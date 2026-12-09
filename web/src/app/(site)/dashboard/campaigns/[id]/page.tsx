import type { Metadata } from "next";
import Link from "next/link";
import { notFound, redirect } from "next/navigation";
import { type ReactNode, Suspense } from "react";
import { DocumentButton } from "@/components/document-button";
import { ShareButton } from "@/components/share-button";
import { Card, Notice, Pill, ProgressBar, buttonClass } from "@/components/ui";
import type { Campaign, CampaignFunds, Donation, Payout } from "@/lib/api/types";
import { type StageTone, campaignProgress } from "@/lib/campaign-progress";
import { documentKindLabel, formatDate, parseCampaignId } from "@/lib/campaigns";
import { formatPaise, percentRaised } from "@/lib/money";
import { firstParam } from "@/lib/navigation";
import { userApi } from "@/lib/server/api";
import { campaignStatus, documentStatus, payoutStatus } from "@/lib/status";
import { documentIdOf } from "@/lib/uploads";
import { AddDocumentForm } from "./add-document-form";

export const metadata: Metadata = { title: "Your campaign" };

type Api = Awaited<ReturnType<typeof userApi>>["api"];

export default function ManageCampaignPage({ params, searchParams }: PageProps<"/dashboard/campaigns/[id]">) {
  return (
    <Suspense fallback={<div className="h-[640px] animate-pulse rounded-card bg-white" aria-busy="true" />}>
      <ManageCampaign params={params} searchParams={searchParams} />
    </Suspense>
  );
}

async function ManageCampaign({
  params,
  searchParams,
}: {
  params: PageProps<"/dashboard/campaigns/[id]">["params"];
  searchParams: PageProps<"/dashboard/campaigns/[id]">["searchParams"];
}) {
  const [{ api, user }, { id }, query] = await Promise.all([userApi(), params, searchParams]);
  const campaignId = parseCampaignId(id);
  if (!campaignId) notFound();
  if (!user) redirect(`/login?next=/dashboard/campaigns/${campaignId}`);

  const { data: campaign, response } = await api.GET("/api/v1/campaigns/{id}", {
    params: { path: { id: campaignId } },
  });
  if (!campaign) {
    if ([400, 403, 404].includes(response.status)) notFound();
    throw new Error(`The campaign could not be loaded (status ${response.status}).`);
  }
  // Live campaigns are public, but only their beneficiary and administrators manage them.
  if (campaign.beneficiaryId !== user.id && user.role !== "ADMIN") notFound();
  const beneficiaryId = campaign.beneficiaryId ?? user.id;

  const [{ data: funds }, { data: payouts }, { data: donations }, { data: owner }] = await Promise.all([
    api.GET("/api/v1/payouts/campaign/{campaignId}/funds", { params: { path: { campaignId } } }),
    api.GET("/api/v1/payouts/beneficiary/{beneficiaryId}", { params: { path: { beneficiaryId } } }),
    api.GET("/api/v1/donations/campaign/{campaignId}", { params: { path: { campaignId } } }),
    api.GET("/api/v1/auth/users/{userId}", { params: { path: { userId: beneficiaryId } } }),
  ]);
  const campaignPayouts = (payouts ?? []).filter((payout) => payout.campaignId === campaignId);
  const received = (donations ?? []).filter((donation) => donation.status === "CAPTURED");
  const isPublic = campaign.status === "ACTIVE" || campaign.status === "COMPLETED";
  const status = campaignStatus(campaign.status);
  const stages = campaignProgress({
    status: campaign.status,
    createdAt: campaign.createdAt,
    endDate: campaign.endDate,
    identity: owner?.kycStatus,
    identitySent: Boolean(owner?.kycDocumentUrl),
    payouts: campaignPayouts,
  });
  const missing = Number(firstParam(query.missing) ?? 0);

  return (
    <>
      {firstParam(query.created) ? (
        <Notice tone="ok">Your campaign was sent for review. Its progress is shown on this page.</Notice>
      ) : null}
      {missing > 0 ? (
        <Notice tone="warn">
          {missing === 1 ? "One document" : `${missing} documents`} could not be added. Please add{" "}
          {missing === 1 ? "it" : "them"} again below.
        </Notice>
      ) : null}

      <div className="flex flex-wrap items-center justify-between gap-4">
        <div className="min-w-0">
          <p className="text-[13px] font-semibold tracking-[0.8px] text-muted uppercase">Campaign · #{campaign.id}</p>
          <h1 className="mt-1.5 text-[30px] leading-tight font-bold">{campaign.title}</h1>
          <div className="mt-2">
            <Pill className={status.className}>{status.label}</Pill>
          </div>
        </div>
        {isPublic ? (
          <div className="flex flex-wrap gap-2.5">
            <Link href={`/campaigns/${campaign.id}`} className={buttonClass("secondary")}>
              View public page
            </Link>
            <ShareButton path={`/campaigns/${campaign.id}`} title={campaign.title ?? "MicroLift campaign"} />
          </div>
        ) : null}
      </div>

      <Card className="p-6">
        <h2 className="mb-4 text-lg font-bold">Progress</h2>
        <ol className="grid grid-cols-[repeat(auto-fit,minmax(150px,1fr))] gap-3">
          {stages.map((stage) => (
            <li key={stage.label} className="flex flex-col gap-2">
              <div className={`h-1.5 rounded-full ${BAR[stage.tone]}`} aria-hidden="true" />
              <span className="text-sm font-semibold">{stage.label}</span>
              <span className="text-[13px] text-muted">
                <span className="sr-only">{TONE_WORDS[stage.tone]}: </span>
                {stage.note}
              </span>
            </li>
          ))}
        </ol>
        {owner?.kycStatus !== "VERIFIED" && campaign.beneficiaryId === user.id ? (
          <p className="mt-4 text-sm">
            <Link href="/dashboard/identity" className="font-semibold">
              Go to your identity check
            </Link>
          </p>
        ) : null}
      </Card>

      <Figures campaign={campaign} funds={funds} payouts={campaignPayouts} received={received} />

      <div className="flex flex-wrap items-start gap-6">
        <div className="flex min-w-0 flex-[999_1_480px] flex-col gap-6">
          <Payouts payouts={campaignPayouts} />
          <RecentDonations donations={received} api={api} />
        </div>
        <Card className="flex min-w-0 flex-[1_1_320px] flex-col gap-3 p-6">
          <h2 className="text-lg font-bold">Documents</h2>
          <p className="text-sm text-muted">Only you and MicroLift administrators can open these.</p>
          {(campaign.documents ?? []).length === 0 ? (
            <p className="text-sm text-muted">No documents yet.</p>
          ) : (
            <ul className="flex flex-col gap-2.5">
              {(campaign.documents ?? []).map((document) => {
                const fileId = documentIdOf(document.url);
                const shown = documentStatus(document.status);
                return (
                  <li
                    key={document.id}
                    className="flex flex-wrap items-center justify-between gap-2 rounded-control border border-line px-3.5 py-3"
                  >
                    <span className="text-sm font-medium">{documentKindLabel(document.type)}</span>
                    <span className="flex items-center gap-2">
                      <Pill className={shown.className}>{shown.label}</Pill>
                      {fileId ? <DocumentButton fileId={fileId} label="Open" /> : null}
                    </span>
                  </li>
                );
              })}
            </ul>
          )}
          {campaign.beneficiaryId === user.id && (campaign.documents ?? []).length < 20 ? (
            <AddDocumentForm campaignId={campaignId} />
          ) : null}
        </Card>
      </div>
    </>
  );
}

const BAR: Record<StageTone, string> = {
  done: "bg-brand",
  current: "bg-warn",
  todo: "bg-line",
  stopped: "bg-danger",
};

const TONE_WORDS: Record<StageTone, string> = {
  done: "Done",
  current: "Now",
  todo: "Later",
  stopped: "Stopped",
};

function Figures({
  campaign,
  funds,
  payouts,
  received,
}: {
  campaign: Campaign;
  funds: CampaignFunds | undefined;
  payouts: Payout[];
  received: Donation[];
}) {
  const percent = percentRaised(campaign.raisedAmountMinor, campaign.goalAmountMinor);
  const paid = payouts.filter((payout) => payout.status === "PROCESSED").length;
  const anonymous = received.filter((donation) => donation.anonymous).length;
  return (
    <div className="grid grid-cols-[repeat(auto-fit,minmax(200px,1fr))] gap-4">
      <Figure label="Raised" value={formatPaise(campaign.raisedAmountMinor)}>
        <div className="mt-2.5">
          <ProgressBar percent={percent} label={`${percent}% of the goal raised`} />
        </div>
        <div className="mt-1.5 text-[13px] text-muted">
          {percent}% of {formatPaise(campaign.goalAmountMinor)}
        </div>
      </Figure>
      <Figure label="Paid out" value={formatPaise(funds?.paidOutMinor ?? 0)}>
        <div className="mt-1.5 text-[13px] text-muted">{paid === 1 ? "1 payout" : `${paid} payouts`}</div>
      </Figure>
      <Figure label="Available for payout" value={funds ? formatPaise(funds.availableMinor) : "—"}>
        <div className="mt-1.5 text-[13px] text-muted">
          {funds ? `After ${formatPaise(funds.feesMinor ?? 0)} in payment fees` : "Not available right now"}
        </div>
      </Figure>
      <Figure label="Donations" value={String(received.length)}>
        <div className="mt-1.5 text-[13px] text-muted">
          {received.length === 0 ? "None yet" : anonymous > 0 ? `${anonymous} anonymous` : "All with their names"}
        </div>
      </Figure>
    </div>
  );
}

function Figure({ label, value, children }: { label: string; value: string; children?: ReactNode }) {
  return (
    <Card className="rounded-[14px] p-5">
      <div className="text-[13px] text-muted">{label}</div>
      <div className="mt-1.5 font-display text-[28px] font-bold">{value}</div>
      {children}
    </Card>
  );
}

function Payouts({ payouts }: { payouts: Payout[] }) {
  const newestFirst = [...payouts].sort((a, b) => (b.createdAt ?? "").localeCompare(a.createdAt ?? ""));
  return (
    <Card className="p-6">
      <h2 className="text-lg font-bold">Payouts</h2>
      <p className="mt-1 text-sm leading-relaxed text-muted">
        Our team pays out the money raised: one administrator prepares each payment and a second approves it. When the
        bank transfer is made, its reference appears here.
      </p>
      {newestFirst.length === 0 ? (
        <p className="mt-4 text-sm text-muted">No payouts yet.</p>
      ) : (
        <div className="mt-4 overflow-x-auto">
          <table className="w-full min-w-[480px] border-collapse text-sm">
            <thead>
              <tr className="text-left text-muted">
                <th className="border-b border-line px-2 py-2.5 font-semibold">Date</th>
                <th className="border-b border-line px-2 py-2.5 font-semibold">Amount</th>
                <th className="border-b border-line px-2 py-2.5 font-semibold">Status</th>
                <th className="border-b border-line px-2 py-2.5 font-semibold">Bank reference</th>
              </tr>
            </thead>
            <tbody>
              {newestFirst.map((payout) => {
                const shown = payoutStatus(payout.status);
                return (
                  <tr key={payout.id}>
                    <td className="border-b border-line-soft px-2 py-3 text-muted">{formatDate(payout.createdAt)}</td>
                    <td className="border-b border-line-soft px-2 py-3 font-semibold">
                      {formatPaise(payout.amountMinor)}
                    </td>
                    <td className="border-b border-line-soft px-2 py-3">
                      <Pill className={shown.className}>{shown.label}</Pill>
                      {payout.status === "REJECTED" && payout.rejectionReason ? (
                        <div className="mt-1 text-xs text-muted">{payout.rejectionReason}</div>
                      ) : null}
                    </td>
                    <td className="border-b border-line-soft px-2 py-3 font-mono text-xs">
                      {payout.transactionReference ?? "—"}
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      )}
    </Card>
  );
}

async function RecentDonations({ donations, api }: { donations: Donation[]; api: Api }) {
  const recent = [...donations]
    .sort((a, b) => (b.donatedAt ?? b.createdAt ?? "").localeCompare(a.donatedAt ?? a.createdAt ?? ""))
    .slice(0, 8);
  const donorIds = [
    ...new Set(recent.filter((donation) => !donation.anonymous && donation.donorId).map((d) => d.donorId as number)),
  ];
  const names = new Map<number, string>();
  await Promise.all(
    donorIds.map(async (donorId) => {
      const { data } = await api.GET("/api/v1/auth/users/{userId}", { params: { path: { userId: donorId } } });
      if (data?.fullName) names.set(donorId, data.fullName);
    }),
  );

  return (
    <Card className="p-6">
      <h2 className="text-lg font-bold">Recent donations</h2>
      {recent.length === 0 ? (
        <p className="mt-3 text-sm text-muted">No donations yet.</p>
      ) : (
        <ul className="mt-3 flex flex-col">
          {recent.map((donation) => (
            <li
              key={donation.id}
              className="flex flex-wrap items-center justify-between gap-2 border-b border-line-soft py-3 last:border-b-0"
            >
              <span className="text-sm font-medium">
                {donation.anonymous || !donation.donorId
                  ? "Anonymous donor"
                  : (names.get(donation.donorId) ?? "A donor")}
              </span>
              <span className="flex items-center gap-3 text-sm">
                <span className="text-muted">{formatDate(donation.donatedAt ?? donation.createdAt)}</span>
                <strong>{formatPaise(donation.amountMinor)}</strong>
              </span>
            </li>
          ))}
        </ul>
      )}
    </Card>
  );
}
