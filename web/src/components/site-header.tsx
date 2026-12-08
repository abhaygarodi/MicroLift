import Link from "next/link";
import { Suspense } from "react";
import { currentUser } from "@/lib/server/api";
import { SignOutButton } from "./sign-out-button";
import { Logo, buttonClass } from "./ui";

const NAV = [
  { href: "/campaigns", label: "Explore causes" },
  { href: "/#how", label: "How it works" },
  { href: "/#trust", label: "Transparency" },
  { href: "/register?role=BENEFICIARY", label: "Start a fundraiser" },
];

export function SiteHeader() {
  return (
    <header className="border-b border-line bg-white">
      <div className="mx-auto flex max-w-[1240px] flex-wrap items-center justify-between gap-x-6 gap-y-3 px-5 py-4 sm:px-8">
        <Link href="/" className="text-ink no-underline hover:text-ink" aria-label="MicroLift home">
          <Logo />
        </Link>
        <nav aria-label="Main" className="flex flex-wrap gap-x-7 gap-y-2 text-[15px] font-medium">
          {NAV.map((item) => (
            <Link key={item.href} href={item.href} className="text-ink no-underline hover:text-brand">
              {item.label}
            </Link>
          ))}
        </nav>
        <Suspense fallback={<div className="h-11 w-52" aria-hidden="true" />}>
          <AccountLinks />
        </Suspense>
      </div>
    </header>
  );
}

async function AccountLinks() {
  const user = await currentUser();
  if (!user) {
    return (
      <div className="flex gap-3">
        <Link href="/login" className={buttonClass("secondary")}>
          Sign in
        </Link>
        <Link href="/campaigns" className={buttonClass("primary")}>
          Donate ₹10+
        </Link>
      </div>
    );
  }
  const firstName = user.fullName.split(" ")[0] || "you";
  return (
    <div className="flex items-center gap-3">
      <Link href={user.role === "ADMIN" ? "/admin" : "/dashboard"} className={buttonClass("secondary")}>
        {user.role === "ADMIN" ? "Admin" : "My dashboard"}
      </Link>
      <Link href="/dashboard/account" className="hidden text-sm text-muted hover:text-ink md:inline">
        Hi, {firstName}
      </Link>
      <SignOutButton className="text-sm font-semibold text-muted hover:text-ink" />
    </div>
  );
}
