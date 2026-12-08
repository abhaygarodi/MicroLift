"use client";
import Link from "next/link";
import { usePathname } from "next/navigation";

export type NavTab = { href: string; label: string; exact?: boolean };

/** A row of section links; the one for the current page is marked for screen readers too. */
export function NavTabs({ label, items }: { label: string; items: NavTab[] }) {
  const pathname = usePathname();
  return (
    <nav aria-label={label} className="-mx-1 flex gap-1 overflow-x-auto border-b border-line">
      {items.map((item) => {
        const active = item.exact ? pathname === item.href : pathname.startsWith(item.href);
        return (
          <Link
            key={item.href}
            href={item.href}
            aria-current={active ? "page" : undefined}
            className={`border-b-2 px-3.5 py-3 text-[15px] font-medium whitespace-nowrap ${
              active ? "border-brand text-brand-dark" : "border-transparent text-body hover:text-ink"
            }`}
          >
            {item.label}
          </Link>
        );
      })}
    </nav>
  );
}
