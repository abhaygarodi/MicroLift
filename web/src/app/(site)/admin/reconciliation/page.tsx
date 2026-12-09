import type { Metadata } from "next";
import Link from "next/link";
import { Suspense } from "react";
import { Card, Notice, Pill } from "@/components/ui";
import { findingLabel, runStatus } from "@/lib/admin";
import { formatDateTime, parseCampaignId } from "@/lib/campaigns";
import { formatPaise } from "@/lib/money";
import { firstParam } from "@/lib/navigation";
import { type AdminApi, adminApi } from "@/lib/server/admin";
import { ApiUnavailable } from "@/lib/server/api";
import { RefreshWhileRunning, StartRun } from "./run-actions";

export const metadata: Metadata = { title: "Reconciliation" };

export default function ReconciliationPage({ searchParams }: PageProps<"/admin/reconciliation">) {
  return (
    <Suspense fallback={<div className="h-[480px] animate-pulse rounded-card bg-white" aria-busy="true" />}>
      <Reconciliation searchParams={searchParams} />
    </Suspense>
  );
}

async function Reconciliation({ searchParams }: { searchParams: PageProps<"/admin/reconciliation">["searchParams"] }) {
  const [{ api }, query] = await Promise.all([adminApi("/admin/reconciliation"), searchParams]);
  const [runs, administrators] = await Promise.all([
    api.GET("/api/v1/reconciliation/runs"),
    api.GET("/api/v1/admin/administrators"),
  ]);
  if (!runs.data) throw new ApiUnavailable("Reconciliation runs", runs.response.status);
  const names = new Map((administrators.data ?? []).map((admin) => [admin.id, admin.fullName]));
  const running = runs.data.some((run) => run.status === "RUNNING");
  const chosen = parseCampaignId(firstParam(query.run) ?? "") ?? runs.data[0]?.id ?? null;

  return (
    <>
      <RefreshWhileRunning running={running} />
      <div className="flex flex-wrap items-start justify-between gap-4">
        <div>
          <h1 className="text-[30px] font-bold">Reconciliation</h1>
          <p className="mt-1.5 max-w-[720px] text-[15px] text-muted">
            Every night the donations received are compared with each campaign&apos;s total, with the payouts, and with
            what Razorpay reports. Anything that does not add up is listed here.
          </p>
        </div>
        <StartRun running={running} />
      </div>

      {chosen ? <Findings api={api} runId={chosen} /> : null}

      <Card className="p-6">
        <h2 className="text-lg font-bold">Latest checks</h2>
        {runs.data.length === 0 ? (
          <p className="mt-3 text-sm text-muted">No check has run yet.</p>
        ) : (
          <div className="mt-4 overflow-x-auto">
            <table className="w-full min-w-[760px] border-collapse text-sm">
              <thead>
                <tr className="text-left text-muted">
                  <th className="border-b border-line px-2 py-2.5 font-semibold">Started</th>
                  <th className="border-b border-line px-2 py-2.5 font-semibold">By</th>
                  <th className="border-b border-line px-2 py-2.5 font-semibold">Result</th>
                  <th className="border-b border-line px-2 py-2.5 font-semibold">Campaigns</th>
                  <th className="border-b border-line px-2 py-2.5 font-semibold">Payments</th>
                  <th className="border-b border-line px-2 py-2.5 font-semibold">Problems</th>
                </tr>
              </thead>
              <tbody>
                {runs.data.map((run) => {
                  const shown = runStatus(run.status);
                  const current = run.id === chosen;
                  return (
                    <tr key={run.id} className={current ? "bg-page" : undefined}>
                      <td className="border-b border-line-soft px-2 py-3">
                        <Link
                          href={`/admin/reconciliation?run=${run.id}`}
                          aria-current={current ? "true" : undefined}
                          className="font-medium"
                        >
                          {formatDateTime(run.startedAt)}
                        </Link>
                      </td>
                      <td className="border-b border-line-soft px-2 py-3 text-muted">
                        {run.trigger === "SCHEDULED"
                          ? "Nightly schedule"
                          : (names.get(run.startedBy) ?? "An administrator")}
                      </td>
                      <td className="border-b border-line-soft px-2 py-3">
                        <Pill className={shown.className}>{shown.label}</Pill>
                      </td>
                      <td className="border-b border-line-soft px-2 py-3">{run.campaignsChecked ?? 0}</td>
                      <td className="border-b border-line-soft px-2 py-3">{run.paymentsChecked ?? 0}</td>
                      <td className="border-b border-line-soft px-2 py-3">
                        {(run.discrepancies ?? 0) + (run.checksFailed ?? 0)}
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        )}
      </Card>
    </>
  );
}

async function Findings({ api, runId }: { api: AdminApi; runId: number }) {
  const { data, response } = await api.GET("/api/v1/reconciliation/runs/{id}", { params: { path: { id: runId } } });
  if (!data?.run) {
    if (response.status === 404 || response.status === 400) {
      return <Notice tone="warn">Check #{runId} was not found.</Notice>;
    }
    throw new ApiUnavailable("The check", response.status);
  }
  const { run } = data;
  const findings = data.findings ?? [];
  const shown = runStatus(run.status);

  return (
    <Card className="flex flex-col gap-4 p-6">
      <div className="flex flex-wrap items-center gap-3">
        <h2 className="text-lg font-bold">Check of {formatDateTime(run.startedAt)}</h2>
        <Pill className={shown.className}>{shown.label}</Pill>
      </div>
      {run.status === "RUNNING" ? (
        <p className="text-sm text-muted">Still running. This page updates by itself.</p>
      ) : findings.length === 0 ? (
        <p className="text-sm text-muted">
          Nothing to report: {run.campaignsChecked ?? 0} campaigns and {run.paymentsChecked ?? 0} payments were
          compared.
        </p>
      ) : (
        <ul className="flex flex-col gap-2.5">
          {findings.map((finding, index) => (
            <li
              key={`${finding.kind}-${finding.campaignId}-${finding.donationId}-${index}`}
              className="flex flex-col gap-1 rounded-control border border-line px-4 py-3"
            >
              <span className="text-sm font-semibold">{findingLabel(finding.kind)}</span>
              <span className="text-[13px] text-muted">
                {finding.campaignId ? (
                  <Link href={`/dashboard/campaigns/${finding.campaignId}`}>Campaign #{finding.campaignId}</Link>
                ) : null}
                {finding.donationId ? ` · donation #${finding.donationId}` : ""}
                {finding.expectedMinor != null && finding.actualMinor != null
                  ? ` · expected ${formatPaise(finding.expectedMinor)}, found ${formatPaise(finding.actualMinor)}`
                  : ""}
              </span>
              {finding.detail ? <span className="text-[13px] text-body">{finding.detail}</span> : null}
            </li>
          ))}
        </ul>
      )}
    </Card>
  );
}
