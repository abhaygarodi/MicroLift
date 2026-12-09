import type { Metadata } from "next";
import Link from "next/link";
import { type ReactNode, Suspense } from "react";
import { Card, Pill } from "@/components/ui";
import type { Payout } from "@/lib/api/types";
import { formatDate } from "@/lib/campaigns";
import { formatPaise } from "@/lib/money";
import { type AdminApi, adminApi } from "@/lib/server/admin";
import { ApiUnavailable } from "@/lib/server/api";
import { payoutStatus } from "@/lib/status";
import { ApprovedPayoutActions, type PayableCampaign, PendingPayoutActions, PreparePayout } from "./payout-actions";

export const metadata: Metadata = { title: "Payouts" };

export default function PayoutsPage() {
  return (
    <Suspense fallback={<div className="h-[560px] animate-pulse rounded-card bg-white" aria-busy="true" />}>
      <Payouts />
    </Suspense>
  );
}

type Names = { campaigns: Map<number, string>; people: Map<number, string> };

async function Payouts() {
  const { api, user } = await adminApi("/admin/payouts");
  const [payouts, administrators, beneficiaries, payableCampaigns] = await Promise.all([
    api.GET("/api/v1/payouts"),
    api.GET("/api/v1/admin/administrators"),
    api.GET("/api/v1/admin/beneficiaries"),
    api.GET("/api/v1/campaigns/payable"),
  ]);
  if (!payouts.data) throw new ApiUnavailable("Payouts", payouts.response.status);

  const people = new Map<number, string>();
  for (const person of [...(administrators.data ?? []), ...(beneficiaries.data ?? [])]) {
    if (person.id && person.fullName) people.set(person.id, person.fullName);
  }
  // Open or fully funded campaigns that raised money.
  const payable = payableCampaigns.data ?? [];
  const campaigns = new Map<number, string>();
  for (const campaign of payable) if (campaign.id) campaigns.set(campaign.id, campaign.title ?? "");
  await nameOtherCampaigns(api, payouts.data, campaigns);
  const names: Names = { campaigns, people };

  const options: PayableCampaign[] = payable
    .filter((campaign) => campaign.id && (campaign.raisedAmountMinor ?? 0) > 0)
    .map((campaign) => ({
      id: campaign.id as number,
      title: campaign.title ?? `Campaign #${campaign.id}`,
      beneficiary: people.get(campaign.beneficiaryId ?? 0) ?? "unknown beneficiary",
    }))
    .sort((a, b) => a.title.localeCompare(b.title));

  const byNewest = [...payouts.data].sort((a, b) => (b.createdAt ?? "").localeCompare(a.createdAt ?? ""));
  const pending = byNewest.filter((payout) => payout.status === "PENDING");
  const approved = byNewest.filter((payout) => payout.status === "APPROVED");
  const history = byNewest.filter((payout) => payout.status === "PROCESSED" || payout.status === "REJECTED");

  return (
    <>
      <div>
        <h1 className="text-[30px] font-bold">Payouts</h1>
        <p className="mt-1.5 max-w-[760px] text-[15px] text-muted">
          One administrator prepares a payout, which sets the money aside. A second administrator approves it. Then the
          bank transfer is made and its reference recorded here, which marks the payout paid.
        </p>
      </div>

      <div className="flex flex-wrap items-start gap-6">
        <Card className="flex min-w-0 flex-[1_1_340px] flex-col gap-4 p-6">
          <h2 className="text-lg font-bold">Prepare a payout</h2>
          <PreparePayout campaigns={options} />
        </Card>

        <div className="flex min-w-0 flex-[999_1_560px] flex-col gap-6">
          <Section
            title="Waiting for a second approval"
            count={pending.length}
            empty="Nothing is waiting for approval."
          >
            {pending.map((payout) => (
              <PayoutCard key={payout.id} payout={payout} names={names}>
                <PendingPayoutActions payoutId={payout.id as number} preparedByMe={payout.requestedBy === user.id} />
              </PayoutCard>
            ))}
          </Section>
          <Section title="Approved: make the transfer" count={approved.length} empty="No approved payouts are waiting.">
            {approved.length > 0 ? (
              <p className="text-sm text-muted">
                Bank details are not collected on this site yet: confirm the beneficiary&apos;s account with them before
                making the transfer.
              </p>
            ) : null}
            {approved.map((payout) => (
              <PayoutCard key={payout.id} payout={payout} names={names}>
                <ApprovedPayoutActions payoutId={payout.id as number} />
              </PayoutCard>
            ))}
          </Section>
        </div>
      </div>

      <Card className="p-6">
        <h2 className="text-lg font-bold">Paid and rejected</h2>
        {history.length === 0 ? (
          <p className="mt-3 text-sm text-muted">No payouts have been paid or rejected yet.</p>
        ) : (
          <History payouts={history} names={names} />
        )}
      </Card>
    </>
  );
}

/** Payouts can belong to campaigns that are no longer live; look those titles up one by one. */
async function nameOtherCampaigns(api: AdminApi, payouts: Payout[], campaigns: Map<number, string>) {
  const missing = [...new Set(payouts.map((payout) => payout.campaignId))].filter(
    (id): id is number => typeof id === "number" && !campaigns.has(id),
  );
  await Promise.all(
    missing.map(async (id) => {
      const { data } = await api.GET("/api/v1/campaigns/{id}", { params: { path: { id } } });
      campaigns.set(id, data?.title ?? `Campaign #${id}`);
    }),
  );
}

function Section({
  title,
  count,
  empty,
  children,
}: {
  title: string;
  count: number;
  empty: string;
  children: ReactNode;
}) {
  return (
    <section aria-label={title} className="flex flex-col gap-3">
      <h2 className="text-lg font-bold">
        {title} <span className="font-normal text-muted">({count})</span>
      </h2>
      {count === 0 ? <p className="text-sm text-muted">{empty}</p> : children}
    </section>
  );
}

function PayoutCard({ payout, names, children }: { payout: Payout; names: Names; children: ReactNode }) {
  const preparedBy = names.people.get(payout.requestedBy ?? 0) ?? "an administrator";
  const approvedBy = payout.approvedBy ? (names.people.get(payout.approvedBy) ?? "an administrator") : null;
  return (
    <Card className="flex flex-col gap-4 p-5">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div className="min-w-0">
          <CampaignName id={payout.campaignId} names={names} className="font-semibold" />
          <p className="mt-1 text-[13px] text-muted">
            To {names.people.get(payout.beneficiaryId ?? 0) ?? "the beneficiary"} · prepared by {preparedBy} on{" "}
            {formatDate(payout.createdAt)}
            {approvedBy ? ` · approved by ${approvedBy} on ${formatDate(payout.approvedAt)}` : ""}
          </p>
        </div>
        <span className="font-display text-2xl font-bold">{formatPaise(payout.amountMinor)}</span>
      </div>
      {children}
    </Card>
  );
}

/** Payouts made before payouts were tied to campaigns have no campaign. */
function CampaignName({ id, names, className }: { id: number | undefined; names: Names; className?: string }) {
  if (!id) return <span className="text-muted">Not tied to a campaign</span>;
  return (
    <Link href={`/dashboard/campaigns/${id}`} className={className}>
      {names.campaigns.get(id) ?? `Campaign #${id}`}
    </Link>
  );
}

function History({ payouts, names }: { payouts: Payout[]; names: Names }) {
  return (
    <div className="mt-4 overflow-x-auto">
      <table className="w-full min-w-[720px] border-collapse text-sm">
        <thead>
          <tr className="text-left text-muted">
            <th className="border-b border-line px-2 py-2.5 font-semibold">Prepared</th>
            <th className="border-b border-line px-2 py-2.5 font-semibold">Campaign</th>
            <th className="border-b border-line px-2 py-2.5 font-semibold">To</th>
            <th className="border-b border-line px-2 py-2.5 font-semibold">Amount</th>
            <th className="border-b border-line px-2 py-2.5 font-semibold">Status</th>
            <th className="border-b border-line px-2 py-2.5 font-semibold">Reference or reason</th>
          </tr>
        </thead>
        <tbody>
          {payouts.map((payout) => {
            const shown = payoutStatus(payout.status);
            return (
              <tr key={payout.id}>
                <td className="border-b border-line-soft px-2 py-3 text-muted">{formatDate(payout.createdAt)}</td>
                <td className="border-b border-line-soft px-2 py-3">
                  <CampaignName id={payout.campaignId} names={names} />
                </td>
                <td className="border-b border-line-soft px-2 py-3">
                  {names.people.get(payout.beneficiaryId ?? 0) ?? "—"}
                </td>
                <td className="border-b border-line-soft px-2 py-3 font-semibold">{formatPaise(payout.amountMinor)}</td>
                <td className="border-b border-line-soft px-2 py-3">
                  <Pill className={shown.className}>{shown.label}</Pill>
                </td>
                <td className="border-b border-line-soft px-2 py-3 text-xs">
                  {payout.status === "PROCESSED" ? (
                    <span className="font-mono">{payout.transactionReference}</span>
                  ) : (
                    (payout.rejectionReason ?? "—")
                  )}
                </td>
              </tr>
            );
          })}
        </tbody>
      </table>
    </div>
  );
}
