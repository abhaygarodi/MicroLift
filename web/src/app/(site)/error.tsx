"use client";
import { buttonClass } from "@/components/ui";

// Shown when a page fails to load, for example because a service is down. The details stay
// in the server log; the person gets a way to try again.
export default function SiteError({ retry }: { error: unknown; retry: () => void }) {
  return (
    <div className="mx-auto flex max-w-[640px] flex-col items-start gap-4 px-6 py-20">
      <h1 className="text-3xl font-bold">Something went wrong</h1>
      <p className="text-[17px] text-muted">
        This page could not be loaded right now. Your donations and account are safe. Please try again in a moment.
      </p>
      <button type="button" onClick={() => retry()} className={buttonClass("primary")}>
        Try again
      </button>
    </div>
  );
}
