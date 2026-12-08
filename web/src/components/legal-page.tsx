import type { ReactNode } from "react";
import { Notice } from "./ui";

/**
 * The frame of the policy pages. Until a lawyer has reviewed them they carry a visible draft
 * notice, and facts only the owner can supply are left as [BRACKETED] placeholders.
 */
export function LegalPage({ title, updated, children }: { title: string; updated: string; children: ReactNode }) {
  return (
    <article className="mx-auto flex max-w-[760px] flex-col gap-6 px-5 py-12 sm:px-8">
      <header>
        <h1 className="text-4xl font-bold tracking-[-0.5px]">{title}</h1>
        <p className="mt-2 text-sm text-muted">Last updated {updated}</p>
      </header>
      <Notice tone="warn">
        Draft for review. This text has not yet been checked by a lawyer and will be replaced before MicroLift takes
        real donations.
      </Notice>
      <div className="flex flex-col gap-4 text-[16px] leading-[1.7] text-body [&_h2]:mt-4 [&_h2]:text-2xl [&_h2]:font-bold [&_h2]:text-ink [&_li]:ml-5 [&_li]:list-disc">
        {children}
      </div>
    </article>
  );
}
