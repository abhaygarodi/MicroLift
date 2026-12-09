import type { Metadata } from "next";
import Link from "next/link";
import { Suspense } from "react";
import { Card, buttonClass } from "@/components/ui";
import { type AuditEntry, auditActionLabel, auditDetail, parseAuditPage } from "@/lib/admin";
import { formatDateTime } from "@/lib/campaigns";
import { firstParam, pageParam } from "@/lib/navigation";
import { adminApi } from "@/lib/server/admin";
import { ApiUnavailable } from "@/lib/server/api";

export const metadata: Metadata = { title: "Audit log" };

const PAGE_SIZE = 50;

export default function AuditPage({ searchParams }: PageProps<"/admin/audit">) {
  return (
    <Suspense fallback={<div className="h-[560px] animate-pulse rounded-card bg-white" aria-busy="true" />}>
      <Audit searchParams={searchParams} />
    </Suspense>
  );
}

async function Audit({ searchParams }: { searchParams: PageProps<"/admin/audit">["searchParams"] }) {
  const [{ api }, query] = await Promise.all([adminApi("/admin/audit"), searchParams]);
  const page = pageParam(firstParam(query.page));
  const [audit, administrators, beneficiaries] = await Promise.all([
    api.GET("/api/v1/admin/audit", { params: { query: { page, size: PAGE_SIZE } } }),
    api.GET("/api/v1/admin/administrators"),
    api.GET("/api/v1/admin/beneficiaries"),
  ]);
  if (!audit.data) throw new ApiUnavailable("The audit log", audit.response.status);
  const { items, totalPages, totalItems } = parseAuditPage(audit.data);
  const people: People = new Map();
  for (const admin of administrators.data ?? []) {
    if (admin.id) people.set(admin.id, { name: admin.fullName ?? "", beneficiary: false });
  }
  for (const person of beneficiaries.data ?? []) {
    if (person.id) people.set(person.id, { name: person.fullName ?? "", beneficiary: true });
  }

  return (
    <>
      <div>
        <h1 className="text-[30px] font-bold">Audit log</h1>
        <p className="mt-1.5 max-w-[760px] text-[15px] text-muted">
          What administrators did to accounts: invitations, identity reviews and deletions, newest first. Campaign,
          payout and document actions are recorded in each service&apos;s log.
        </p>
      </div>

      <Card className="p-6">
        {items.length === 0 ? (
          <p className="text-sm text-muted">{page === 0 ? "Nothing recorded yet." : "No entries on this page."}</p>
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full min-w-[720px] border-collapse text-sm">
              <thead>
                <tr className="text-left text-muted">
                  <th className="border-b border-line px-2 py-2.5 font-semibold">When</th>
                  <th className="border-b border-line px-2 py-2.5 font-semibold">Who</th>
                  <th className="border-b border-line px-2 py-2.5 font-semibold">What</th>
                  <th className="border-b border-line px-2 py-2.5 font-semibold">On</th>
                  <th className="border-b border-line px-2 py-2.5 font-semibold">Result</th>
                </tr>
              </thead>
              <tbody>
                {items.map((entry) => (
                  <tr key={entry.id}>
                    <td className="border-b border-line-soft px-2 py-3 whitespace-nowrap text-muted">
                      {formatDateTime(entry.occurredAt)}
                    </td>
                    <td className="border-b border-line-soft px-2 py-3">
                      {entry.actorId ? (people.get(entry.actorId)?.name ?? `Account #${entry.actorId}`) : "The system"}
                    </td>
                    <td className="border-b border-line-soft px-2 py-3">{auditActionLabel(entry.action)}</td>
                    <td className="border-b border-line-soft px-2 py-3">
                      <Target entry={entry} people={people} />
                    </td>
                    <td className="border-b border-line-soft px-2 py-3 text-muted">
                      {auditDetail(entry.action, entry.detail)}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
        {totalPages > 1 ? (
          <nav aria-label="Audit log pages" className="mt-5 flex flex-wrap items-center justify-between gap-3">
            <span className="text-sm text-muted">
              Page {page + 1} of {totalPages} · {totalItems} entries
            </span>
            <span className="flex gap-2.5">
              {page > 0 ? (
                <Link href={`/admin/audit?page=${page - 1}`} className={buttonClass("secondary")}>
                  Newer
                </Link>
              ) : null}
              {page + 1 < totalPages ? (
                <Link href={`/admin/audit?page=${page + 1}`} className={buttonClass("secondary")}>
                  Older
                </Link>
              ) : null}
            </span>
          </nav>
        ) : null}
      </Card>
    </>
  );
}

type People = Map<number, { name: string; beneficiary: boolean }>;

/** What was acted on: a person by name (a link for beneficiaries), a campaign, or its number. */
function Target({ entry, people }: { entry: AuditEntry; people: People }) {
  if (!entry.targetId) return <>—</>;
  if (entry.targetType === "USER") {
    const person = people.get(Number(entry.targetId));
    if (person?.beneficiary) return <Link href={`/admin?person=${entry.targetId}`}>{person.name}</Link>;
    if (person) return <>{person.name}</>;
  }
  if (entry.targetType === "CAMPAIGN" && entry.action !== "CAMPAIGN_DELETED") {
    return <Link href={`/dashboard/campaigns/${entry.targetId}`}>Campaign #{entry.targetId}</Link>;
  }
  const kind = entry.targetType === "USER" ? "Account" : entry.targetType === "CAMPAIGN" ? "Campaign" : "Item";
  return (
    <>
      {kind} #{entry.targetId}
    </>
  );
}
