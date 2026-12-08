import Link from "next/link";

export function SiteFooter() {
  return (
    <footer className="mx-auto flex max-w-[1240px] flex-wrap justify-between gap-4 px-5 py-8 text-sm text-muted sm:px-8">
      <span>© MicroLift</span>
      <nav aria-label="Policies" className="flex flex-wrap gap-5">
        <Link href="/terms">Terms</Link>
        <Link href="/privacy">Privacy</Link>
        <Link href="/refunds">Refunds</Link>
      </nav>
    </footer>
  );
}
