import type { Metadata } from "next";
import Link from "next/link";
import { type ReactNode, Suspense } from "react";
import { DocumentButton } from "@/components/document-button";
import { Picture } from "@/components/picture";
import { Card, Notice, Pill } from "@/components/ui";
import type { Campaign, User } from "@/lib/api/types";
import { campaignApprovalBlock } from "@/lib/admin";
import { categoryLabel, documentKindLabel, formatDate, parseCampaignId } from "@/lib/campaigns";
import { formatPaise } from "@/lib/money";
import { firstParam } from "@/lib/navigation";
import { type AdminApi, adminApi } from "@/lib/server/admin";
import { ApiUnavailable } from "@/lib/server/api";
import { campaignStatus, documentStatus, identityState } from "@/lib/status";
import { documentIdOf } from "@/lib/uploads";
import { CampaignDecision, IdentityDecision } from "./review-actions";

export const metadata: Metadata = { title: "Verification" };

export default function VerificationPage({ searchParams }: PageProps<"/admin">) {
  return (
    <Suspense fallback={<div className="h-[560px] animate-pulse rounded-card bg-white" aria-busy="true" />}>
      <Verification searchParams={searchParams} />
    </Suspense>
  );
}

type Selection = { kind: "campaign"; id: number } | { kind: "person"; id: number } | null;

async function Verification({ searchParams }: { searchParams: PageProps<"/admin">["searchParams"] }) {
  const [{ api }, query] = await Promise.all([adminApi("/admin"), searchParams]);
  const [campaigns, beneficiaries] = await Promise.all([
    api.GET("/api/v1/campaigns/pending"),
    api.GET("/api/v1/admin/beneficiaries"),
  ]);
  if (!campaigns.data) throw new ApiUnavailable("Campaigns waiting for review", campaigns.response.status);
  if (!beneficiaries.data) throw new ApiUnavailable("Beneficiaries", beneficiaries.response.status);

  const people = new Map(beneficiaries.data.map((person) => [person.id, person]));
  const waitingCampaigns = [...campaigns.data].sort((a, b) => (a.createdAt ?? "").localeCompare(b.createdAt ?? ""));
  const waitingPeople = beneficiaries.data
    .filter((person) => person.kycStatus === "PENDING" && person.kycDocumentUrl)
    .sort((a, b) => (a.createdAt ?? "").localeCompare(b.createdAt ?? ""));

  const campaignParam = parseCampaignId(firstParam(query.campaign) ?? "");
  const personParam = parseCampaignId(firstParam(query.person) ?? "");
  let selected: Selection = campaignParam
    ? { kind: "campaign", id: campaignParam }
    : personParam
      ? { kind: "person", id: personParam }
      : null;
  if (!selected && waitingCampaigns[0]?.id) selected = { kind: "campaign", id: waitingCampaigns[0].id };
  if (!selected && waitingPeople[0]?.id) selected = { kind: "person", id: waitingPeople[0].id };

  return (
    <>
      <div>
        <h1 className="text-[30px] font-bold">Verification queue</h1>
        <p className="mt-1.5 text-[15px] text-muted">
          {waitingCampaigns.length === 0 && waitingPeople.length === 0
            ? "Nothing is waiting for review."
            : `${countOf(waitingCampaigns.length, "campaign")} and ${countOf(
                waitingPeople.length,
                "identity check",
              )} waiting, oldest first.`}
        </p>
      </div>

      <div className="flex flex-wrap items-start gap-6">
        <div className="flex min-w-0 flex-[1_1_300px] flex-col gap-6">
          <QueueSection title="Campaigns" empty="No campaigns are waiting.">
            {waitingCampaigns.map((campaign) => {
              const owner = people.get(campaign.beneficiaryId);
              const identity = identityState(owner?.kycStatus, Boolean(owner?.kycDocumentUrl));
              return (
                <QueueItem
                  key={campaign.id}
                  href={`/admin?campaign=${campaign.id}`}
                  current={selected?.kind === "campaign" && selected.id === campaign.id}
                  title={campaign.title ?? `Campaign #${campaign.id}`}
                  lines={[
                    `${owner?.fullName ?? "Unknown beneficiary"} · ${categoryLabel(campaign.category)}`,
                    `Goal ${formatPaise(campaign.goalAmountMinor)} · sent ${formatDate(campaign.createdAt)}`,
                  ]}
                  pill={<Pill className={identity.className}>Identity: {identity.label.toLowerCase()}</Pill>}
                />
              );
            })}
          </QueueSection>
          <QueueSection title="Identity checks" empty="No identity documents are waiting.">
            {waitingPeople.map((person) => (
              <QueueItem
                key={person.id}
                href={`/admin?person=${person.id}`}
                current={selected?.kind === "person" && selected.id === person.id}
                title={person.fullName ?? `Account #${person.id}`}
                lines={[person.email ?? "", `Member since ${formatDate(person.createdAt)}`]}
              />
            ))}
          </QueueSection>
        </div>

        <div className="flex min-w-0 flex-[999_1_560px] flex-col gap-6">
          {selected?.kind === "campaign" ? <CampaignReview api={api} campaignId={selected.id} /> : null}
          {selected?.kind === "person" ? <PersonReview api={api} userId={selected.id} /> : null}
          {!selected ? (
            <Card className="p-7 text-[15px] text-muted">
              New campaigns and identity documents appear here when beneficiaries send them.
            </Card>
          ) : null}
        </div>
      </div>
    </>
  );
}

function countOf(count: number, noun: string): string {
  return `${count} ${noun}${count === 1 ? "" : "s"}`;
}

function QueueSection({ title, empty, children }: { title: string; empty: string; children: ReactNode[] }) {
  return (
    <section aria-label={title} className="flex flex-col gap-2.5">
      <h2 className="text-[13px] font-semibold tracking-[0.8px] text-muted uppercase">
        {title} ({children.length})
      </h2>
      {children.length === 0 ? (
        <p className="text-sm text-muted">{empty}</p>
      ) : (
        <ul className="flex flex-col gap-2.5">{children}</ul>
      )}
    </section>
  );
}

function QueueItem({
  href,
  current,
  title,
  lines,
  pill,
}: {
  href: string;
  current: boolean;
  title: string;
  lines: string[];
  pill?: ReactNode;
}) {
  return (
    <li>
      <Link
        href={href}
        aria-current={current ? "true" : undefined}
        className={`flex flex-col gap-1 rounded-card border bg-white px-4 py-3.5 text-ink no-underline hover:border-brand hover:text-ink ${
          current ? "border-brand ring-1 ring-brand" : "border-line"
        }`}
      >
        <span className="font-semibold">{title}</span>
        {lines.map((line) => (
          <span key={line} className="text-[13px] text-muted">
            {line}
          </span>
        ))}
        {pill ? <span className="mt-1">{pill}</span> : null}
      </Link>
    </li>
  );
}

const CHECKS = [
  "The beneficiary's identity document has been accepted, and the name matches the campaign.",
  "The documents show the need the story describes: reports, estimates, bills or fee notices.",
  "The goal is in line with the amounts in the documents.",
  "The story and picture are fit for the public and share no one's private details without consent.",
];

async function CampaignReview({ api, campaignId }: { api: AdminApi; campaignId: number }) {
  const { data: campaign, response } = await api.GET("/api/v1/campaigns/{id}", {
    params: { path: { id: campaignId } },
  });
  if (!campaign) {
    if (response.status === 404 || response.status === 400) {
      return <Notice tone="warn">Campaign #{campaignId} was not found. It may have been deleted.</Notice>;
    }
    throw new ApiUnavailable("The campaign", response.status);
  }
  const ownerId = campaign.beneficiaryId;
  const { data: owner } = ownerId
    ? await api.GET("/api/v1/auth/users/{userId}", { params: { path: { userId: ownerId } } })
    : { data: undefined };
  const status = campaignStatus(campaign.status);
  const documentSent = Boolean(owner?.kycDocumentUrl);
  const identity = identityState(owner?.kycStatus, documentSent);
  const identityFile = documentIdOf(owner?.kycDocumentUrl);
  const documents = campaign.documents ?? [];

  return (
    <Card className="flex flex-col gap-6 p-7">
      <div className="flex flex-wrap items-start justify-between gap-4">
        <div className="min-w-0">
          <p className="text-[13px] font-semibold tracking-[0.8px] text-muted uppercase">Campaign · #{campaign.id}</p>
          <h2 className="mt-1.5 text-2xl leading-tight font-bold">{campaign.title}</h2>
          <div className="mt-2 flex flex-wrap gap-2">
            <Pill className={status.className}>{status.label}</Pill>
          </div>
        </div>
        <Link href={`/dashboard/campaigns/${campaign.id}`} className="text-sm font-semibold">
          Donations and payouts
        </Link>
      </div>

      {campaign.imageUrl ? (
        <Picture
          src={campaign.imageUrl}
          label="No picture"
          className="aspect-[16/9] w-full max-w-[560px] rounded-card"
        />
      ) : (
        <p className="text-sm text-muted">No picture was added.</p>
      )}

      <Facts campaign={campaign} owner={owner} />

      <section aria-labelledby="identity-heading" className="flex flex-col gap-2.5">
        <h3 id="identity-heading" className="text-lg font-bold">
          Beneficiary&apos;s identity
        </h3>
        <div className="flex flex-wrap items-center gap-2.5">
          <Pill className={identity.className}>{identity.label}</Pill>
          {identityFile ? <DocumentButton fileId={identityFile} label="Open identity document" /> : null}
          {ownerId ? (
            <Link href={`/admin?person=${ownerId}`} className="text-sm font-semibold">
              Review identity
            </Link>
          ) : null}
        </div>
      </section>

      <section aria-labelledby="story-heading" className="flex flex-col gap-2.5">
        <h3 id="story-heading" className="text-lg font-bold">
          Story
        </h3>
        <div className="max-h-[320px] overflow-y-auto rounded-control border border-line-soft p-4 text-[15px] leading-relaxed whitespace-pre-line text-body">
          {campaign.description}
        </div>
      </section>

      <section aria-labelledby="documents-heading" className="flex flex-col gap-2.5">
        <h3 id="documents-heading" className="text-lg font-bold">
          Documents ({documents.length})
        </h3>
        {documents.length === 0 ? (
          <p className="text-sm text-muted">No documents were added.</p>
        ) : (
          <ul className="flex flex-col gap-2.5">
            {documents.map((document) => {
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
        <p className="text-[13px] text-muted">Every opening of a private document is recorded.</p>
      </section>

      <section aria-labelledby="checks-heading" className="flex flex-col gap-2.5">
        <h3 id="checks-heading" className="text-lg font-bold">
          Before approving, check that
        </h3>
        <ul className="flex list-disc flex-col gap-1.5 pl-5 text-sm text-body">
          {CHECKS.map((check) => (
            <li key={check}>{check}</li>
          ))}
        </ul>
      </section>

      <CampaignDecision
        campaignId={campaignId}
        status={campaign.status ?? ""}
        approvalBlock={campaignApprovalBlock(owner?.kycStatus, documentSent)}
        canDelete={(campaign.raisedAmountMinor ?? 0) === 0}
      />
    </Card>
  );
}

function Facts({ campaign, owner }: { campaign: Campaign; owner: User | undefined }) {
  const rows: [string, ReactNode][] = [
    ["Category", categoryLabel(campaign.category)],
    ["Goal", formatPaise(campaign.goalAmountMinor)],
    ["Raised", formatPaise(campaign.raisedAmountMinor)],
    ["Ends", formatDate(campaign.endDate) || "—"],
    ["Place", campaign.location || "—"],
    ["Sent", formatDate(campaign.createdAt) || "—"],
    ["Beneficiary", owner?.fullName ?? "Unknown"],
    ["Email", owner?.email ?? "—"],
    ["Phone", owner?.phoneNumber ?? "—"],
  ];
  return (
    <dl className="grid grid-cols-[repeat(auto-fill,minmax(180px,1fr))] gap-x-6 gap-y-3.5 text-[15px]">
      {rows.map(([label, value]) => (
        <div key={label} className="min-w-0">
          <dt className="text-[13px] text-muted">{label}</dt>
          <dd className="font-medium break-words">{value}</dd>
        </div>
      ))}
    </dl>
  );
}

async function PersonReview({ api, userId }: { api: AdminApi; userId: number }) {
  const [{ data: person, response }, { data: theirCampaigns }] = await Promise.all([
    api.GET("/api/v1/auth/users/{userId}", { params: { path: { userId } } }),
    api.GET("/api/v1/campaigns/beneficiary/{beneficiaryId}", { params: { path: { beneficiaryId: userId } } }),
  ]);
  if (!person) {
    if (response.status === 404 || response.status === 400) {
      return <Notice tone="warn">Account #{userId} was not found. It may have been deleted.</Notice>;
    }
    throw new ApiUnavailable("The account", response.status);
  }
  const documentSent = Boolean(person.kycDocumentUrl);
  const identity = identityState(person.kycStatus, documentSent);
  const fileId = documentIdOf(person.kycDocumentUrl);

  return (
    <Card className="flex flex-col gap-6 p-7">
      <div>
        <p className="text-[13px] font-semibold tracking-[0.8px] text-muted uppercase">Identity check · #{person.id}</p>
        <h2 className="mt-1.5 text-2xl font-bold">{person.fullName}</h2>
        <div className="mt-2">
          <Pill className={identity.className}>{identity.label}</Pill>
        </div>
      </div>

      <dl className="grid grid-cols-[repeat(auto-fill,minmax(180px,1fr))] gap-x-6 gap-y-3.5 text-[15px]">
        <div className="min-w-0">
          <dt className="text-[13px] text-muted">Email</dt>
          <dd className="font-medium break-words">{person.email}</dd>
        </div>
        <div>
          <dt className="text-[13px] text-muted">Phone</dt>
          <dd className="font-medium">{person.phoneNumber || "—"}</dd>
        </div>
        <div>
          <dt className="text-[13px] text-muted">Email confirmed</dt>
          <dd className="font-medium">{person.emailVerified ? "Yes" : "No"}</dd>
        </div>
        <div>
          <dt className="text-[13px] text-muted">Member since</dt>
          <dd className="font-medium">{formatDate(person.createdAt) || "—"}</dd>
        </div>
      </dl>

      <section aria-labelledby="document-heading" className="flex flex-col gap-2.5">
        <h3 id="document-heading" className="text-lg font-bold">
          Identity document
        </h3>
        {fileId ? (
          <div className="flex flex-wrap items-center gap-3">
            <DocumentButton fileId={fileId} label="Open identity document" />
            <span className="text-[13px] text-muted">The link lasts five minutes; every opening is recorded.</span>
          </div>
        ) : (
          <p className="text-sm text-muted">No document has been sent.</p>
        )}
        <p className="text-sm text-body">
          Accept it only if it is a clear, current government ID and the name matches the account.
        </p>
      </section>

      <IdentityDecision userId={userId} status={person.kycStatus} documentSent={documentSent} />

      <section aria-labelledby="their-campaigns-heading" className="flex flex-col gap-2.5">
        <h3 id="their-campaigns-heading" className="text-lg font-bold">
          Their campaigns
        </h3>
        {!theirCampaigns || theirCampaigns.length === 0 ? (
          <p className="text-sm text-muted">{theirCampaigns ? "None yet." : "Their campaigns could not be loaded."}</p>
        ) : (
          <ul className="flex flex-col gap-2">
            {theirCampaigns.map((campaign) => {
              const shown = campaignStatus(campaign.status);
              return (
                <li key={campaign.id} className="flex flex-wrap items-center justify-between gap-2 text-sm">
                  <Link href={`/admin?campaign=${campaign.id}`} className="font-medium">
                    {campaign.title}
                  </Link>
                  <Pill className={shown.className}>{shown.label}</Pill>
                </li>
              );
            })}
          </ul>
        )}
      </section>
    </Card>
  );
}
