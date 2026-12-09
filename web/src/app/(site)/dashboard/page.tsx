import type { Metadata } from "next";
import Link from "next/link";
import { redirect } from "next/navigation";
import { Suspense } from "react";
import { Card, Notice, Pill, buttonClass } from "@/components/ui";
import type { Campaign, Donation } from "@/lib/api/types";
import { formatDate } from "@/lib/campaigns";
import { formatPaise, percentRaised } from "@/lib/money";
import { firstParam } from "@/lib/navigation";
import { userApi } from "@/lib/server/api";
import { publicCampaign } from "@/lib/server/campaigns";
import type { SessionUser } from "@/lib/server/session";
import { campaignStatus, donationStatus, identityState } from "@/lib/status";
import { ResendVerification } from "./resend-verification";

export const metadata: Metadata = { title: "My dashboard" };

export default function DashboardPage({ searchParams }: PageProps<"/dashboard">) {
  return (
    <Suspense fallback={<div className="h-[420px] animate-pulse rounded-card bg-white" aria-busy="true" />}>
      <Dashboard searchParams={searchParams} />
    </Suspense>
  );
}

async function Dashboard({ searchParams }: { searchParams: PageProps<"/dashboard">["searchParams"] }) {
  const [{ api, user: session }, query] = await Promise.all([userApi(), searchParams]);
  if (!session) redirect("/login?next=/dashboard");

  // The session cookie holds the profile as it was at sign-in; email confirmation and the
  // identity check can change since, so read the current profile.
  const [{ data: profile }, { data: donations, response }] = await Promise.all([
    api.GET("/api/v1/auth/users/{userId}", { params: { path: { userId: session.id } } }),
    api.GET("/api/v1/donations/donor/{donorId}", { params: { path: { donorId: session.id } } }),
  ]);
  const user: SessionUser = {
    ...session,
    fullName: profile?.fullName ?? session.fullName,
    emailVerified: profile?.emailVerified ?? session.emailVerified,
    kycStatus: profile?.kycStatus ?? session.kycStatus,
  };
  const captured = (donations ?? []).filter((donation) => donation.status === "CAPTURED");
  const givenPaise = captured.reduce((sum, donation) => sum + (donation.amountMinor ?? 0), 0);
  const causes = new Set(captured.map((donation) => donation.campaignId)).size;
  const firstName = user.fullName.split(" ")[0] || "there";

  return (
    <>
      {firstParam(query.welcome) ? <Notice tone="ok">Your account is ready. Welcome to MicroLift!</Notice> : null}
      {!user.emailVerified ? (
        <Notice tone="warn">
          Please confirm your email address with the link we sent to <strong>{user.email}</strong>.{" "}
          <ResendVerification />
        </Notice>
      ) : null}

      <div className="flex flex-wrap items-center justify-between gap-4">
        <div>
          <h1 className="text-[30px] font-bold">Namaste, {firstName}</h1>
          <p className="mt-1.5 text-[15px] text-muted">
            {causes > 0
              ? `Your gifts have reached ${causes === 1 ? "1 cause" : `${causes} causes`} so far.`
              : "Your first gift can start at ₹10."}
          </p>
        </div>
        <Link href="/campaigns" className={buttonClass("primary")}>
          {causes > 0 ? "Give again" : "Find a cause"}
        </Link>
      </div>

      <div className="grid grid-cols-[repeat(auto-fit,minmax(200px,1fr))] gap-4">
        <Kpi label="Total given" value={formatPaise(givenPaise)} />
        <Kpi label="Causes supported" value={String(causes)} />
        <Kpi label="Donations" value={String(captured.length)} />
      </div>

      {user.role === "BENEFICIARY" ? (
        <BeneficiaryCampaigns user={user} api={api} documentSent={Boolean(profile?.kycDocumentUrl)} />
      ) : null}
      {user.role === "ADMIN" ? (
        <Notice tone="info">
          Reviews, payouts and users are managed in the{" "}
          <Link href="/admin" className="font-semibold">
            administration area
          </Link>
          .
        </Notice>
      ) : null}

      <Card className="p-6">
        <h2 className="text-xl font-bold">Your donations</h2>
        {!donations ? (
          <p role="alert" className="mt-3 text-muted">
            Your donations could not be loaded right now (status {response.status}). Please refresh in a moment.
          </p>
        ) : donations.length === 0 ? (
          <p className="mt-3 text-muted">You have not donated yet.</p>
        ) : (
          <DonationTable donations={donations} />
        )}
      </Card>
    </>
  );
}

function Kpi({ label, value }: { label: string; value: string }) {
  return (
    <Card className="rounded-[14px] p-5">
      <div className="text-[13px] font-medium text-muted">{label}</div>
      <div className="mt-2 font-display text-[28px] font-bold">{value}</div>
    </Card>
  );
}

async function DonationTable({ donations }: { donations: Donation[] }) {
  const newestFirst = [...donations].sort((a, b) => (b.createdAt ?? "").localeCompare(a.createdAt ?? ""));
  const ids = [...new Set(newestFirst.map((donation) => donation.campaignId).filter((id): id is number => !!id))];
  const titles = new Map<number, string>();
  await Promise.all(
    ids.map(async (id) => {
      const campaign = await publicCampaign(id).catch(() => null);
      if (campaign?.title) titles.set(id, campaign.title);
    }),
  );

  return (
    <div className="mt-3 overflow-x-auto">
      <table className="w-full min-w-[540px] border-collapse text-sm">
        <thead>
          <tr className="text-left text-muted">
            <th className="border-b border-line px-2 py-2.5 font-semibold">Cause</th>
            <th className="border-b border-line px-2 py-2.5 font-semibold">Date</th>
            <th className="border-b border-line px-2 py-2.5 font-semibold">Amount</th>
            <th className="border-b border-line px-2 py-2.5 font-semibold">Status</th>
          </tr>
        </thead>
        <tbody>
          {newestFirst.map((donation) => {
            const status = donationStatus(donation.status);
            const title = donation.campaignId ? titles.get(donation.campaignId) : undefined;
            return (
              <tr key={donation.id}>
                <td className="border-b border-line-soft px-2 py-3 font-medium">
                  {title && donation.campaignId ? (
                    <Link href={`/campaigns/${donation.campaignId}`}>{title}</Link>
                  ) : (
                    `Campaign #${donation.campaignId}`
                  )}
                  {donation.anonymous ? <span className="ml-2 text-xs text-muted">(anonymous)</span> : null}
                </td>
                <td className="border-b border-line-soft px-2 py-3 text-muted">{formatDate(donation.createdAt)}</td>
                <td className="border-b border-line-soft px-2 py-3 font-semibold">
                  {formatPaise(donation.amountMinor)}
                </td>
                <td className="border-b border-line-soft px-2 py-3">
                  <Pill className={status.className}>{status.label}</Pill>
                </td>
              </tr>
            );
          })}
        </tbody>
      </table>
    </div>
  );
}

async function BeneficiaryCampaigns({
  user,
  api,
  documentSent,
}: {
  user: SessionUser;
  api: Awaited<ReturnType<typeof userApi>>["api"];
  documentSent: boolean;
}) {
  const { data: campaigns } = await api.GET("/api/v1/campaigns/beneficiary/{beneficiaryId}", {
    params: { path: { beneficiaryId: user.id } },
  });
  const kyc = identityState(user.kycStatus, documentSent);
  return (
    <Card className="p-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h2 className="text-xl font-bold">Your campaigns</h2>
        <div className="flex flex-wrap items-center gap-3">
          <Link href="/dashboard/identity" className="text-sm text-muted">
            Identity check: <Pill className={kyc.className}>{kyc.label}</Pill>
          </Link>
          <Link href="/dashboard/campaigns/new" className={buttonClass("primary")}>
            Start a campaign
          </Link>
        </div>
      </div>
      {user.kycStatus !== "VERIFIED" ? (
        <div className="mt-4">
          <Notice tone="warn">
            {documentSent
              ? "Your identity document is waiting for review. A campaign goes live only after your identity is checked."
              : "Before a campaign can go live, our team checks your identity."}{" "}
            <Link href="/dashboard/identity" className="font-semibold">
              {documentSent ? "See your identity check" : "Send your ID document"}
            </Link>
          </Notice>
        </div>
      ) : null}
      {!campaigns ? (
        <p role="alert" className="mt-3 text-muted">
          Your campaigns could not be loaded right now. Please refresh in a moment.
        </p>
      ) : campaigns.length === 0 ? (
        <p className="mt-3 text-muted">You have not started a campaign yet.</p>
      ) : (
        <ul className="mt-4 flex flex-col gap-3">
          {campaigns.map((campaign: Campaign) => {
            const status = campaignStatus(campaign.status);
            const percent = percentRaised(campaign.raisedAmountMinor, campaign.goalAmountMinor);
            return (
              <li
                key={campaign.id}
                className="flex flex-wrap items-center justify-between gap-3 rounded-control border border-line px-4 py-3"
              >
                <div>
                  <Link href={`/dashboard/campaigns/${campaign.id}`} className="font-semibold">
                    {campaign.title}
                  </Link>
                  <div className="text-sm text-muted">
                    {formatPaise(campaign.raisedAmountMinor)} of {formatPaise(campaign.goalAmountMinor)} ({percent}%)
                  </div>
                </div>
                <Pill className={status.className}>{status.label}</Pill>
              </li>
            );
          })}
        </ul>
      )}
    </Card>
  );
}
