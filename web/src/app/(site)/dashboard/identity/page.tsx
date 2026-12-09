import type { Metadata } from "next";
import { redirect } from "next/navigation";
import { Suspense } from "react";
import { DocumentButton } from "@/components/document-button";
import { Card, Notice, Pill } from "@/components/ui";
import { userApi } from "@/lib/server/api";
import { identityState } from "@/lib/status";
import { documentIdOf } from "@/lib/uploads";
import { IdentityForm } from "./identity-form";

export const metadata: Metadata = { title: "Identity check" };

export default function IdentityPage() {
  return (
    <Suspense fallback={<div className="h-[480px] animate-pulse rounded-card bg-white" aria-busy="true" />}>
      <Identity />
    </Suspense>
  );
}

async function Identity() {
  const { api, user } = await userApi();
  if (!user) redirect("/login?next=/dashboard/identity");

  const { data: profile } = await api.GET("/api/v1/auth/users/{userId}", { params: { path: { userId: user.id } } });
  const status = profile?.kycStatus ?? user.kycStatus;
  const documentId = documentIdOf(profile?.kycDocumentUrl);
  const state = identityState(status, Boolean(profile?.kycDocumentUrl));

  return (
    <div className="flex flex-wrap items-start gap-6">
      <Card className="flex min-w-0 flex-[999_1_520px] flex-col gap-5 p-7">
        <div>
          <h1 className="text-[30px] font-bold">Identity check</h1>
          <p className="mt-1.5 text-[15px] leading-relaxed text-muted">
            Before a campaign goes live, a MicroLift administrator checks that the person asking for help is who they
            say they are. Donors see that the beneficiary was checked; they never see the document.
          </p>
        </div>

        <div className="flex flex-wrap items-center justify-between gap-3 rounded-control border border-line px-4 py-3">
          <span className="text-sm font-semibold">Status</span>
          <Pill className={state.className}>{state.label}</Pill>
        </div>

        {documentId ? (
          <div className="flex flex-wrap items-center justify-between gap-3 rounded-control border border-line px-4 py-3">
            <span className="text-sm">The document you sent</span>
            <DocumentButton fileId={documentId} />
          </div>
        ) : null}

        {status === "REJECTED" ? (
          <Notice tone="error">
            Your document was not accepted. Please send a clear, complete copy where your name and photo can be read.
          </Notice>
        ) : null}
        {status === "VERIFIED" ? (
          <Notice tone="ok">Your identity is checked. Your campaigns can go live once they are approved.</Notice>
        ) : null}

        {user.role === "BENEFICIARY" ? (
          <IdentityForm
            email={profile?.email ?? user.email}
            replacing={documentId !== null}
            verified={status === "VERIFIED"}
          />
        ) : (
          <Notice tone="info">Only people raising money need an identity check. Donors do not.</Notice>
        )}
      </Card>

      <Card className="flex min-w-0 flex-[1_1_300px] flex-col gap-4 p-6 text-[15px] leading-relaxed text-body">
        <h2 className="text-lg font-bold text-ink">What to send</h2>
        <ul className="flex list-disc flex-col gap-2 pl-5">
          <li>A government photo ID: PAN card, passport, voter ID or driving licence.</li>
          <li>
            If you send an Aadhaar card, use a <strong>masked Aadhaar</strong>, which shows only the last four digits.
          </li>
          <li>A clear photo or scan of the whole card, with your name and photo readable.</li>
        </ul>
        <h2 className="mt-2 text-lg font-bold text-ink">Who can see it</h2>
        <p>
          Only you and MicroLift administrators. It is stored privately, opened only through a link that works for five
          minutes, and every time it is opened is recorded.
        </p>
      </Card>
    </div>
  );
}
