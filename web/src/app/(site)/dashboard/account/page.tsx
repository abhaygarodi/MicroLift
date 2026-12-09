import type { Metadata } from "next";
import Link from "next/link";
import { redirect } from "next/navigation";
import { Suspense } from "react";
import { SignOutButton } from "@/components/sign-out-button";
import { Card, Pill } from "@/components/ui";
import { formatDate } from "@/lib/campaigns";
import { userApi } from "@/lib/server/api";
import { identityState } from "@/lib/status";
import { ResendVerification } from "../resend-verification";
import { ChangePasswordForm } from "./change-password-form";

export const metadata: Metadata = { title: "Account" };

const ROLE_NAMES: Record<string, string> = {
  DONOR: "Donor",
  BENEFICIARY: "Beneficiary (raises money)",
  ADMIN: "Administrator",
};

export default function AccountPage() {
  return (
    <Suspense fallback={<div className="h-[480px] animate-pulse rounded-card bg-white" aria-busy="true" />}>
      <Account />
    </Suspense>
  );
}

async function Account() {
  const { api, user } = await userApi();
  if (!user) redirect("/login?next=/dashboard/account");
  const { data: profile } = await api.GET("/api/v1/auth/users/{userId}", { params: { path: { userId: user.id } } });
  const emailVerified = profile?.emailVerified ?? user.emailVerified;
  const identity = identityState(profile?.kycStatus ?? user.kycStatus, Boolean(profile?.kycDocumentUrl));

  return (
    <div className="flex flex-wrap items-start gap-6">
      <Card className="flex min-w-0 flex-[1_1_420px] flex-col gap-5 p-7">
        <h1 className="text-[30px] font-bold">Your account</h1>
        <dl className="grid grid-cols-[auto_1fr] gap-x-6 gap-y-3.5 text-[15px]">
          <dt className="text-muted">Name</dt>
          <dd className="font-medium">{profile?.fullName ?? user.fullName}</dd>
          <dt className="text-muted">Email</dt>
          <dd className="flex flex-wrap items-center gap-2 font-medium break-all">
            {profile?.email ?? user.email}
            {emailVerified ? (
              <Pill className="bg-ok-soft text-ok-ink">Confirmed</Pill>
            ) : (
              <Pill className="bg-warn-soft text-warn-ink">Not confirmed</Pill>
            )}
          </dd>
          {profile?.phoneNumber ? (
            <>
              <dt className="text-muted">Phone</dt>
              <dd className="font-medium">{profile.phoneNumber}</dd>
            </>
          ) : null}
          <dt className="text-muted">Account type</dt>
          <dd className="font-medium">{ROLE_NAMES[user.role] ?? user.role}</dd>
          {user.role === "BENEFICIARY" ? (
            <>
              <dt className="text-muted">Identity check</dt>
              <dd>
                <Link href="/dashboard/identity">
                  <Pill className={identity.className}>{identity.label}</Pill>
                </Link>
              </dd>
            </>
          ) : null}
          {profile?.createdAt ? (
            <>
              <dt className="text-muted">Member since</dt>
              <dd className="font-medium">{formatDate(profile.createdAt)}</dd>
            </>
          ) : null}
        </dl>
        {!emailVerified ? (
          <p className="text-sm text-body">
            We sent a confirmation link to your email. <ResendVerification />
          </p>
        ) : null}
        <p className="text-sm text-muted">
          To change your name or email address, write to us from that address. Changing them here is not available yet.
        </p>
        <SignOutButton className="self-start text-sm font-semibold text-muted hover:text-ink" />
      </Card>

      <Card className="flex min-w-0 flex-[1_1_380px] flex-col gap-4 p-7">
        <h2 className="text-xl font-bold">Change password</h2>
        <ChangePasswordForm email={profile?.email ?? user.email} />
      </Card>
    </div>
  );
}
