import type { Metadata } from "next";
import Link from "next/link";
import { Suspense } from "react";
import { firstParam } from "@/lib/navigation";
import { RegisterForm } from "./register-form";

export const metadata: Metadata = { title: "Create an account" };

export default function RegisterPage({ searchParams }: PageProps<"/register">) {
  return (
    <div className="flex flex-col gap-5">
      <div>
        <h1 className="text-[30px] font-bold">Create your account</h1>
        <p className="mt-1.5 text-[15px] text-muted">
          Already have one? <Link href="/login">Sign in</Link>
        </p>
      </div>
      <Suspense fallback={<div className="h-[560px]" aria-hidden="true" />}>
        <RegisterFormWithRole searchParams={searchParams} />
      </Suspense>
    </div>
  );
}

async function RegisterFormWithRole({ searchParams }: { searchParams: PageProps<"/register">["searchParams"] }) {
  const query = await searchParams;
  return <RegisterForm initialRole={firstParam(query.role) === "BENEFICIARY" ? "BENEFICIARY" : "DONOR"} />;
}
