"use client";
import { useRouter } from "next/navigation";
import { ConfirmButton } from "@/components/confirm-button";
import { Button, Notice } from "@/components/ui";
import { browserApi } from "@/lib/api/browser";
import { useAdminAction } from "./use-admin-action";

type CampaignState = "PENDING" | "ACTIVE" | "COMPLETED" | "REJECTED" | string;

function setCampaignStatus(id: number, status: "ACTIVE" | "REJECTED") {
  return browserApi.POST("/api/v1/campaigns/{id}/verify", { params: { path: { id }, query: { status } } });
}

/** Approve, reject, take down or delete one campaign. */
export function CampaignDecision({
  campaignId,
  status,
  approvalBlock,
  canDelete,
}: {
  campaignId: number;
  status: CampaignState;
  /** Why the campaign cannot be approved yet, or null. */
  approvalBlock: string | null;
  /** Only campaigns that have received no money may be deleted. */
  canDelete: boolean;
}) {
  const router = useRouter();
  const { run, busy, error } = useAdminAction();
  const canApprove = status === "PENDING" || status === "REJECTED";

  return (
    <div className="flex flex-col gap-3">
      {error ? <Notice tone="error">{error}</Notice> : null}
      <div className="flex flex-wrap gap-2.5">
        {canApprove ? (
          <Button
            disabled={busy || approvalBlock !== null}
            aria-describedby={approvalBlock ? "approval-block" : undefined}
            onClick={() =>
              run(
                () => setCampaignStatus(campaignId, "ACTIVE"),
                "Approved. The campaign is live and can take donations.",
                "The campaign could not be approved.",
              )
            }
          >
            Approve and publish
          </Button>
        ) : null}
        {status === "PENDING" ? (
          <ConfirmButton
            label="Reject"
            question="Reject this campaign? The beneficiary sees it as not approved. You can approve it later."
            confirmLabel="Reject campaign"
            busy={busy}
            onConfirm={() =>
              run(
                () => setCampaignStatus(campaignId, "REJECTED"),
                "Rejected. The beneficiary sees the campaign as not approved.",
                "The campaign could not be rejected.",
              )
            }
          />
        ) : null}
        {status === "ACTIVE" ? (
          <ConfirmButton
            label="Take down"
            question="Take this campaign down? It leaves the public list and stops taking donations. Money already given stays recorded."
            confirmLabel="Take campaign down"
            busy={busy}
            onConfirm={() =>
              run(
                () => setCampaignStatus(campaignId, "REJECTED"),
                "Taken down. The campaign no longer takes donations.",
                "The campaign could not be taken down.",
              )
            }
          />
        ) : null}
        {canDelete ? (
          <ConfirmButton
            label="Delete"
            question="Delete this campaign and its document list for good? This cannot be undone."
            confirmLabel="Delete campaign"
            busy={busy}
            onConfirm={async () => {
              const deleted = await run(
                () => browserApi.DELETE("/api/v1/campaigns/{id}", { params: { path: { id: campaignId } } }),
                "The campaign was deleted.",
                "The campaign could not be deleted.",
              );
              if (deleted) router.replace("/admin");
            }}
          />
        ) : null}
      </div>
      {canApprove && approvalBlock ? (
        <p id="approval-block" className="text-[13px] text-muted">
          {approvalBlock}
        </p>
      ) : null}
    </div>
  );
}

/** Accept or refuse a beneficiary's identity document. */
export function IdentityDecision({
  userId,
  status,
  documentSent,
}: {
  userId: number;
  status: string | undefined;
  documentSent: boolean;
}) {
  const { run, busy, error } = useAdminAction();
  if (!documentSent) {
    return <p className="text-sm text-muted">Nothing to review yet: no identity document has been sent.</p>;
  }

  const review = (decision: "VERIFIED" | "REJECTED") =>
    run(
      () =>
        browserApi.POST("/api/v1/auth/verify-user/{userId}", {
          params: { path: { userId }, query: { status: decision } },
        }),
      decision === "VERIFIED"
        ? "Identity accepted. Their campaigns can now be approved."
        : "Marked as not accepted. They are asked to send a new document.",
      "The identity check could not be saved.",
    );

  return (
    <div className="flex flex-col gap-3">
      {error ? <Notice tone="error">{error}</Notice> : null}
      <div className="flex flex-wrap gap-2.5">
        {status !== "VERIFIED" ? (
          <Button disabled={busy} onClick={() => review("VERIFIED")}>
            Accept identity
          </Button>
        ) : null}
        {status !== "REJECTED" ? (
          <ConfirmButton
            label={status === "VERIFIED" ? "Withdraw acceptance" : "Not accepted"}
            question="Mark this identity document as not accepted? They will need to send a new one, and their campaigns cannot be approved until it is accepted."
            confirmLabel="Mark as not accepted"
            busy={busy}
            onConfirm={() => review("REJECTED")}
          />
        ) : null}
      </div>
    </div>
  );
}
