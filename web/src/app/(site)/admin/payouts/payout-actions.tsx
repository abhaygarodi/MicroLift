"use client";
import { zodResolver } from "@hookform/resolvers/zod";
import { useEffect, useState } from "react";
import { useForm } from "react-hook-form";
import { SelectField, TextAreaField, TextField } from "@/components/form";
import { Button, Notice } from "@/components/ui";
import { browserApi, problemMessage } from "@/lib/api/browser";
import type { CampaignFunds } from "@/lib/api/types";
import { formatPaise } from "@/lib/money";
import {
  type BankReferenceInput,
  type PayoutFormInput,
  type RejectReasonInput,
  bankReferenceSchema,
  payoutSchema,
  rejectReasonSchema,
} from "@/lib/validation";
import { useAdminAction } from "../use-admin-action";

export type PayableCampaign = { id: number; title: string; beneficiary: string };

/** First of the two steps: an administrator sets money aside for a campaign's beneficiary. */
export function PreparePayout({ campaigns }: { campaigns: PayableCampaign[] }) {
  const { run, busy, error } = useAdminAction();
  const [campaignId, setCampaignId] = useState<number | null>(null);
  const [funds, setFunds] = useState<CampaignFunds | null>(null);
  const [fundsError, setFundsError] = useState<string | null>(null);
  const {
    register,
    handleSubmit,
    setError,
    reset,
    formState: { errors },
  } = useForm<PayoutFormInput>({ defaultValues: { amount: "" } });

  async function loadFunds(id: number | null) {
    setCampaignId(id);
    setFunds(null);
    setFundsError(null);
    if (!id) return;
    const {
      data,
      error: failure,
      response,
    } = await browserApi.GET("/api/v1/payouts/campaign/{campaignId}/funds", {
      params: { path: { campaignId: id } },
    });
    if (data) setFunds(data);
    else setFundsError(problemMessage(failure, response.status, "The money available could not be loaded."));
  }

  async function prepare(values: PayoutFormInput) {
    if (!campaignId || !funds) return;
    const parsed = payoutSchema(funds.availableMinor ?? 0).safeParse(values);
    if (!parsed.success) {
      setError("amount", { message: parsed.error.issues[0]?.message ?? "Check the amount" });
      return;
    }
    const amountMinor = parsed.data.amount;
    const title = campaigns.find((campaign) => campaign.id === campaignId)?.title ?? `campaign #${campaignId}`;
    const prepared = await run(
      () => browserApi.POST("/api/v1/payouts", { body: { campaignId, amountMinor } }),
      `${formatPaise(amountMinor)} set aside for “${title}”. Another administrator must now approve it.`,
      "The payout could not be prepared.",
    );
    if (prepared) {
      reset({ amount: "" });
      await loadFunds(campaignId);
    }
  }

  if (campaigns.length === 0) {
    return <p className="text-sm text-muted">No live or finished campaigns yet, so there is nothing to pay out.</p>;
  }

  return (
    <form
      method="post"
      onSubmit={(event) => void handleSubmit(prepare)(event)}
      noValidate
      className="flex flex-col gap-4"
    >
      {error ? <Notice tone="error">{error}</Notice> : null}
      <SelectField
        id="payout-campaign"
        label="Campaign"
        value={campaignId ?? ""}
        onChange={(event) => void loadFunds(event.target.value ? Number(event.target.value) : null)}
      >
        <option value="">Choose a campaign</option>
        {campaigns.map((campaign) => (
          <option key={campaign.id} value={campaign.id}>
            {campaign.title} ({campaign.beneficiary})
          </option>
        ))}
      </SelectField>

      {fundsError ? <Notice tone="error">{fundsError}</Notice> : null}
      {funds ? (
        <dl className="grid grid-cols-[repeat(auto-fill,minmax(150px,1fr))] gap-3 rounded-control bg-page p-4 text-sm">
          <Amount label="Received" paise={funds.receivedMinor} />
          <Amount label="Payment fees" paise={funds.feesMinor} />
          <Amount label="Paid out" paise={funds.paidOutMinor} />
          <Amount label="Set aside, not paid yet" paise={funds.reservedMinor} />
          <Amount label="Available now" paise={funds.availableMinor} strong />
        </dl>
      ) : null}

      <TextField
        id="payout-amount"
        label="Amount in rupees"
        inputMode="decimal"
        autoComplete="off"
        disabled={!funds || (funds.availableMinor ?? 0) <= 0}
        hint={
          funds && (funds.availableMinor ?? 0) <= 0
            ? "Nothing is available to pay out for this campaign."
            : "The amount is set aside at once, so it cannot be paid twice."
        }
        error={errors.amount?.message}
        {...register("amount")}
      />
      <Button type="submit" disabled={busy || !funds || (funds.availableMinor ?? 0) <= 0} className="self-start">
        {busy ? "Preparing…" : "Prepare payout"}
      </Button>
    </form>
  );
}

function Amount({ label, paise, strong = false }: { label: string; paise: number | undefined; strong?: boolean }) {
  return (
    <div>
      <dt className="text-[13px] text-muted">{label}</dt>
      <dd className={strong ? "text-lg font-bold" : "font-semibold"}>{formatPaise(paise ?? 0)}</dd>
    </div>
  );
}

/** Second step: another administrator approves or rejects a prepared payout. */
export function PendingPayoutActions({ payoutId, preparedByMe }: { payoutId: number; preparedByMe: boolean }) {
  const { run, busy, error } = useAdminAction();
  return (
    <div className="flex flex-col gap-2.5">
      {error ? <Notice tone="error">{error}</Notice> : null}
      <div className="flex flex-wrap items-start gap-2.5">
        <Button
          disabled={busy || preparedByMe}
          aria-describedby={preparedByMe ? `own-payout-${payoutId}` : undefined}
          onClick={() =>
            run(
              () => browserApi.PUT("/api/v1/payouts/{id}/approve", { params: { path: { id: payoutId } } }),
              "Approved. Make the bank transfer, then record its reference.",
              "The payout could not be approved.",
            )
          }
        >
          Approve
        </Button>
        <RejectPayout payoutId={payoutId} busy={busy} run={run} />
      </div>
      {preparedByMe ? (
        <p id={`own-payout-${payoutId}`} className="text-[13px] text-muted">
          You prepared this payout, so another administrator must approve it.
        </p>
      ) : null}
    </div>
  );
}

/** Last step: the transfer was made; its bank reference is recorded and the payout is paid. */
export function ApprovedPayoutActions({ payoutId }: { payoutId: number }) {
  const { run, busy, error } = useAdminAction();
  const {
    register,
    handleSubmit,
    formState: { errors },
  } = useForm<BankReferenceInput>({
    resolver: zodResolver(bankReferenceSchema),
    defaultValues: { bankReference: "" },
  });

  return (
    <div className="flex flex-col gap-2.5">
      {error ? <Notice tone="error">{error}</Notice> : null}
      <form
        method="post"
        onSubmit={(event) =>
          void handleSubmit((values) =>
            run(
              () =>
                browserApi.PUT("/api/v1/payouts/{id}/paid", {
                  params: { path: { id: payoutId } },
                  body: { bankReference: values.bankReference },
                }),
              "Recorded as paid. The beneficiary sees the bank reference.",
              "The payout could not be recorded as paid.",
            ),
          )(event)
        }
        noValidate
        className="flex flex-wrap items-end gap-2.5"
      >
        <div className="min-w-[220px] flex-1">
          <TextField
            id={`bank-reference-${payoutId}`}
            label="Bank transfer reference (UTR)"
            autoComplete="off"
            error={errors.bankReference?.message}
            {...register("bankReference")}
          />
        </div>
        <Button type="submit" disabled={busy}>
          Mark as paid
        </Button>
      </form>
      <RejectPayout payoutId={payoutId} busy={busy} run={run} />
    </div>
  );
}

type Run = ReturnType<typeof useAdminAction>["run"];

function RejectPayout({ payoutId, busy, run }: { payoutId: number; busy: boolean; run: Run }) {
  const [open, setOpen] = useState(false);
  const {
    register,
    handleSubmit,
    reset,
    setFocus,
    formState: { errors },
  } = useForm<RejectReasonInput>({
    resolver: zodResolver(rejectReasonSchema),
    defaultValues: { reason: "" },
  });

  useEffect(() => {
    if (open) setFocus("reason");
  }, [open, setFocus]);

  if (!open) {
    return (
      <Button variant="danger" disabled={busy} onClick={() => setOpen(true)}>
        Reject
      </Button>
    );
  }
  return (
    <form
      method="post"
      onSubmit={(event) =>
        void handleSubmit(async (values) => {
          const rejected = await run(
            () =>
              browserApi.PUT("/api/v1/payouts/{id}/reject", {
                params: { path: { id: payoutId } },
                body: { reason: values.reason },
              }),
            "Rejected. The money set aside is available again.",
            "The payout could not be rejected.",
          );
          if (rejected) {
            reset();
            setOpen(false);
          }
        })(event)
      }
      noValidate
      className="flex basis-full flex-col gap-3 rounded-control bg-page p-4"
    >
      <TextAreaField
        id={`reject-reason-${payoutId}`}
        label="Why is this payout not made?"
        hint="The beneficiary sees this."
        error={errors.reason?.message}
        {...register("reason")}
      />
      <div className="flex flex-wrap gap-2">
        <Button type="submit" variant="danger" disabled={busy}>
          {busy ? "Working…" : "Reject payout"}
        </Button>
        <Button
          variant="secondary"
          disabled={busy}
          onClick={() => {
            reset();
            setOpen(false);
          }}
        >
          Cancel
        </Button>
      </div>
    </form>
  );
}
