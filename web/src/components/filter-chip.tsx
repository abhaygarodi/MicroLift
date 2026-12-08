import Link from "next/link";

/** A rounded filter link; the active one is dark, as in the design. */
export function FilterChip({ href, label, active = false }: { href: string; label: string; active?: boolean }) {
  return (
    <Link
      href={href}
      aria-current={active ? "page" : undefined}
      className={
        active
          ? "inline-flex min-h-11 items-center rounded-full bg-ink px-4 text-sm font-semibold text-white no-underline hover:text-white"
          : "inline-flex min-h-11 items-center rounded-full border border-control bg-white px-4 text-sm font-semibold text-ink no-underline hover:text-ink"
      }
    >
      {label}
    </Link>
  );
}
