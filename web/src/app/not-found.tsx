import Link from "next/link";
import { Logo, buttonClass } from "@/components/ui";

export default function NotFound() {
  return (
    <main id="main" className="mx-auto flex min-h-screen max-w-[640px] flex-col items-start justify-center gap-5 px-6">
      <Link href="/" className="no-underline" aria-label="MicroLift home">
        <Logo />
      </Link>
      <h1 className="text-4xl font-bold">This page does not exist</h1>
      <p className="text-[17px] text-muted">The link may be old, or the campaign may no longer be public.</p>
      <div className="flex flex-wrap gap-3">
        <Link href="/campaigns" className={buttonClass("primary")}>
          Explore causes
        </Link>
        <Link href="/" className={buttonClass("secondary")}>
          Home
        </Link>
      </div>
    </main>
  );
}
