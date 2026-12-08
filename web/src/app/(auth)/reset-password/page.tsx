import type { Metadata } from "next";
import { Suspense } from "react";
import { firstParam } from "@/lib/navigation";
import { ResetPasswordForm } from "./reset-password-form";

export const metadata: Metadata = { title: "Choose a new password" };

export default function ResetPasswordPage({ searchParams }: PageProps<"/reset-password">) {
  return (
    <div className="flex flex-col gap-5">
      <div>
        <h1 className="text-[30px] font-bold">Choose a new password</h1>
        <p className="mt-1.5 text-[15px] text-muted">You will be signed out everywhere and can then sign in with it.</p>
      </div>
      <Suspense fallback={<div className="h-[240px]" aria-hidden="true" />}>
        <FormWithToken searchParams={searchParams} />
      </Suspense>
    </div>
  );
}

async function FormWithToken({ searchParams }: { searchParams: PageProps<"/reset-password">["searchParams"] }) {
  const token = firstParam((await searchParams).token) ?? "";
  return <ResetPasswordForm token={token} />;
}
