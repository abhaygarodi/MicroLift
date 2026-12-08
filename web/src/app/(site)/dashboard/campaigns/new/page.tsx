import type { Metadata } from "next";
import Link from "next/link";
import { redirect } from "next/navigation";
import { Suspense } from "react";
import { Card, Notice } from "@/components/ui";
import { currentUser } from "@/lib/server/api";
import { NewCampaignForm } from "./new-campaign-form";

export const metadata: Metadata = { title: "Start a campaign" };

export default function NewCampaignPage() {
  return (
    <Suspense fallback={<div className="h-[640px] animate-pulse rounded-card bg-white" aria-busy="true" />}>
      <NewCampaign />
    </Suspense>
  );
}

async function NewCampaign() {
  const user = await currentUser();
  if (!user) redirect("/login?next=/dashboard/campaigns/new");
  if (user.role !== "BENEFICIARY") {
    return (
      <Notice tone="info">
        Campaigns are started from a beneficiary account. <Link href="/register?role=BENEFICIARY">Create one</Link> to
        raise money for yourself or your family.
      </Notice>
    );
  }

  return (
    <div className="flex flex-wrap items-start gap-6">
      <div className="flex min-w-0 flex-[999_1_600px] flex-col gap-6">
        <div>
          <h1 className="text-[30px] font-bold">Start a campaign</h1>
          <p className="mt-1.5 text-[15px] text-muted">
            Tell donors what the money is for. Our team reviews every campaign before it is shown.
          </p>
        </div>
        <NewCampaignForm beneficiaryId={user.id} />
      </div>

      <Card className="flex min-w-0 flex-[1_1_300px] flex-col gap-4 p-6 text-[15px] leading-relaxed text-body lg:sticky lg:top-6">
        <h2 className="text-lg font-bold text-ink">What happens next</h2>
        <ol className="flex list-decimal flex-col gap-2 pl-5">
          <li>
            An administrator checks your identity (<Link href="/dashboard/identity">identity check</Link>) and the
            documents you send here.
          </li>
          <li>Once approved, the campaign is live and anyone can donate from ₹10.</li>
          <li>You follow every donation on your campaign&apos;s page in this dashboard.</li>
          <li>
            Payouts are made by our team: one administrator prepares each payment and a second approves it before money
            is sent.
          </li>
        </ol>
        <p className="text-sm text-muted">
          You can add more documents later from the campaign&apos;s page if our team asks for them.
        </p>
      </Card>
    </div>
  );
}
