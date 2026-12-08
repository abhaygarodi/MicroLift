import type { Metadata } from "next";
import { Suspense } from "react";
import { firstParam } from "@/lib/navigation";
import { ConfirmEmail } from "./confirm-email";

export const metadata: Metadata = { title: "Confirm your email" };

export default function VerifyEmailPage({ searchParams }: PageProps<"/verify-email">) {
  return (
    <div className="flex flex-col gap-5">
      <h1 className="text-[30px] font-bold">Confirm your email</h1>
      <Suspense fallback={<div className="h-[120px]" aria-hidden="true" />}>
        <ConfirmWithToken searchParams={searchParams} />
      </Suspense>
    </div>
  );
}

async function ConfirmWithToken({ searchParams }: { searchParams: PageProps<"/verify-email">["searchParams"] }) {
  const token = firstParam((await searchParams).token) ?? "";
  return <ConfirmEmail token={token} />;
}
