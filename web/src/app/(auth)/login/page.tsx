import type { Metadata } from "next";
import Link from "next/link";
import { Suspense } from "react";
import { Notice } from "@/components/ui";
import { firstParam, safeNextPath } from "@/lib/navigation";
import { LoginForm } from "./login-form";

export const metadata: Metadata = { title: "Sign in" };

export default function LoginPage({ searchParams }: PageProps<"/login">) {
  return (
    <div className="flex flex-col gap-5">
      <div>
        <h1 className="text-[30px] font-bold">Welcome back</h1>
        <p className="mt-1.5 text-[15px] text-muted">
          New here? <Link href="/register">Create an account</Link>
        </p>
      </div>
      <Suspense fallback={<div className="h-[300px]" aria-hidden="true" />}>
        <LoginFormWithDestination searchParams={searchParams} />
      </Suspense>
    </div>
  );
}

async function LoginFormWithDestination({ searchParams }: { searchParams: PageProps<"/login">["searchParams"] }) {
  const query = await searchParams;
  return (
    <>
      {firstParam(query.changed) ? (
        <Notice tone="ok">Your password was changed and every device was signed out. Sign in with the new one.</Notice>
      ) : null}
      <LoginForm next={safeNextPath(firstParam(query.next))} />
    </>
  );
}
