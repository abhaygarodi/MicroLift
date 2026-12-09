"use client";
import { zodResolver } from "@hookform/resolvers/zod";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { useForm, useWatch } from "react-hook-form";
import { Checkbox } from "@/components/form";
import { Notice, buttonClass } from "@/components/ui";
import { browserApi, newIdempotencyKey, problemMessage } from "@/lib/api/browser";
import type { Donation } from "@/lib/api/types";
import { MAX_DONATION_PAISE, MIN_DONATION_PAISE, formatPaise, rupeesToPaise } from "@/lib/money";
import { CheckoutClosed, payWithRazorpay, type RazorpayProof } from "@/lib/razorpay";
import { donationSchema, type DonationFormInput, type DonationFormOutput } from "@/lib/validation";

const QUICK_AMOUNTS = [10, 50, 100, 500];

type Props = {
  campaignId: number;
  campaignTitle: string;
  donor: { name: string; email: string } | null;
  ownCampaign: boolean;
};

type Stage = "choose" | "paying" | "confirming" | "done";

export function DonatePanel({ campaignId, campaignTitle, donor, ownCampaign }: Props) {
  const router = useRouter();
  const [stage, setStage] = useState<Stage>("choose");
  const [error, setError] = useState<string | null>(null);
  const [donation, setDonation] = useState<Donation | null>(null);

  const {
    register,
    handleSubmit,
    setValue,
    control,
    formState: { errors },
  } = useForm<DonationFormInput, unknown, DonationFormOutput>({
    resolver: zodResolver(donationSchema),
    defaultValues: { amount: "100", anonymous: false },
  });

  const amountText = useWatch({ control, name: "amount" });
  const parsedPaise = rupeesToPaise(amountText ?? "");
  const chosenPaise =
    parsedPaise !== null && parsedPaise >= MIN_DONATION_PAISE && parsedPaise <= MAX_DONATION_PAISE ? parsedPaise : null;
  const busy = stage === "paying" || stage === "confirming";

  async function donate(values: DonationFormOutput) {
    setError(null);
    setStage("paying");
    try {
      const {
        data: order,
        error: orderError,
        response,
      } = await browserApi.POST("/api/v1/donations/orders", {
        body: { campaignId, amountMinor: values.amount, anonymous: values.anonymous },
        params: { header: { "Idempotency-Key": newIdempotencyKey() } },
      });
      if (!order?.orderId) {
        throw new Error(problemMessage(orderError, response.status, "The donation could not be started."));
      }

      let proof: RazorpayProof;
      if (order.gateway === "RAZORPAY") {
        if (!order.keyId || !order.amountMinor || !order.currency) throw new Error("The payment could not be started.");
        proof = await payWithRazorpay(
          { keyId: order.keyId, orderId: order.orderId, amountMinor: order.amountMinor, currency: order.currency },
          { description: campaignTitle, donorName: donor?.name, donorEmail: donor?.email },
        );
      } else {
        // The stand-in provider of a developer's machine: no money moves.
        const {
          data: fake,
          error: fakeError,
          response: fakeResponse,
        } = await browserApi.POST("/api/v1/donations/fake-checkout", { body: { orderId: order.orderId } });
        if (!fake?.paymentId || !fake.signature) {
          throw new Error(problemMessage(fakeError, fakeResponse.status, "The test payment did not work."));
        }
        proof = { orderId: order.orderId, paymentId: fake.paymentId, signature: fake.signature };
      }

      setStage("confirming");
      const {
        data: confirmed,
        error: confirmError,
        response: confirmResponse,
      } = await browserApi.POST("/api/v1/donations/confirm", { body: proof });
      if (!confirmed) {
        const fallback =
          confirmResponse.status === 402
            ? "The payment was not completed. If money left your account, it will be returned automatically."
            : "The donation could not be confirmed.";
        throw new Error(problemMessage(confirmError, confirmResponse.status, fallback));
      }
      setDonation(confirmed);
      setStage("done");
      // The campaign total is updated from the donation service a moment later; show it then.
      router.refresh();
      window.setTimeout(() => router.refresh(), 2500);
    } catch (failure) {
      setStage("choose");
      setError(
        failure instanceof CheckoutClosed
          ? "The payment window was closed. You have not been charged."
          : failure instanceof Error
            ? failure.message
            : "The donation did not go through. Please try again.",
      );
    }
  }

  if (stage === "done" && donation) {
    return (
      <div className="flex flex-col gap-4" role="status">
        <h2 className="text-2xl font-bold">Thank you!</h2>
        <p className="text-[15px] leading-relaxed text-body">
          Your donation of <strong>{formatPaise(donation.amountMinor)}</strong> to {campaignTitle} is confirmed. A
          receipt is on its way to your email.
        </p>
        <div className="flex flex-wrap gap-3">
          <Link href="/dashboard" className={buttonClass("primary")}>
            See my donations
          </Link>
          <button type="button" className={buttonClass("secondary")} onClick={() => setStage("choose")}>
            Give again
          </button>
        </div>
      </div>
    );
  }

  return (
    <form method="post" onSubmit={handleSubmit(donate)} noValidate className="flex flex-col gap-[18px]">
      <fieldset disabled={busy || ownCampaign} className="flex flex-col gap-[18px]">
        <legend className="mb-2.5 text-sm font-semibold">Choose an amount</legend>
        <div className="grid grid-cols-4 gap-2">
          {QUICK_AMOUNTS.map((rupees) => {
            const selected = chosenPaise === rupees * 100;
            return (
              <button
                key={rupees}
                type="button"
                aria-pressed={selected}
                onClick={() => setValue("amount", String(rupees), { shouldValidate: true })}
                className={`min-h-12 rounded-control text-[15px] font-semibold ${
                  selected
                    ? "border-2 border-brand bg-brand-soft text-brand-dark"
                    : "border border-control bg-white text-ink"
                }`}
              >
                ₹{rupees}
              </button>
            );
          })}
        </div>
        <div className="flex flex-col gap-1.5">
          <label htmlFor="donation-amount" className="text-sm font-semibold">
            Or enter your own (min ₹10)
          </label>
          <div className="relative">
            <span aria-hidden="true" className="absolute top-1/2 left-3.5 -translate-y-1/2 text-muted">
              ₹
            </span>
            <input
              id="donation-amount"
              inputMode="decimal"
              autoComplete="off"
              aria-invalid={errors.amount ? true : undefined}
              aria-describedby={errors.amount ? "donation-amount-error" : undefined}
              className="h-12 w-full rounded-control border border-control bg-white pr-3.5 pl-8 text-[15px] aria-[invalid=true]:border-danger"
              {...register("amount")}
            />
          </div>
          {errors.amount ? (
            <p id="donation-amount-error" className="text-[13px] font-medium text-danger">
              {errors.amount.message}
            </p>
          ) : null}
        </div>
        <Checkbox id="donation-anonymous" label="Donate anonymously" {...register("anonymous")} />
      </fieldset>

      {error ? <Notice tone="error">{error}</Notice> : null}

      {ownCampaign ? (
        <Notice tone="info">This is your own campaign, so you cannot donate to it.</Notice>
      ) : donor ? (
        <button type="submit" disabled={busy} className={buttonClass("primary", "lg", "h-[54px] text-[17px]")}>
          {stage === "paying"
            ? "Waiting for payment…"
            : stage === "confirming"
              ? "Confirming…"
              : chosenPaise
                ? `Donate ${formatPaise(chosenPaise)} via UPI / Card`
                : "Donate via UPI / Card"}
        </button>
      ) : (
        <Link
          href={`/login?next=${encodeURIComponent(`/campaigns/${campaignId}`)}`}
          className={buttonClass("primary", "lg", "h-[54px] text-[17px]")}
        >
          Sign in to donate
        </Link>
      )}
      <p className="text-center text-[13px] leading-normal text-muted">
        Payments are handled by Razorpay. A receipt is emailed to you once your donation is confirmed.
      </p>
    </form>
  );
}
