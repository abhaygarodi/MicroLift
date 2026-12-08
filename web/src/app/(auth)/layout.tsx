import Link from "next/link";
import { Logo } from "@/components/ui";

// The two-panel layout of the sign-in screen in the design: a navy panel with the promise,
// and the form on the light side.
export default function AuthLayout({ children }: { children: React.ReactNode }) {
  return (
    <div className="flex min-h-screen flex-wrap">
      <aside className="flex flex-[1_1_420px] flex-col justify-between gap-10 bg-ink p-10 text-white sm:p-14">
        <Link href="/" className="text-white no-underline hover:text-white" aria-label="MicroLift home">
          <Logo dark />
        </Link>
        <div>
          <p className="font-display text-4xl leading-[1.1] font-bold tracking-[-1px] sm:text-[44px]">
            One account.
            <br />
            Three ways to help.
          </p>
          <p className="mt-[18px] max-w-[420px] text-[17px] leading-relaxed text-on-dark">
            Donors fund verified needs, beneficiaries track their campaign, and administrators keep every rupee
            accountable.
          </p>
        </div>
        <p className="text-[13px] text-subtle">Your session is kept in secure cookies that page scripts cannot read.</p>
      </aside>
      <main id="main" className="flex min-w-0 flex-[999_1_560px] items-center justify-center p-8 sm:p-14">
        <div className="w-full max-w-[440px]">{children}</div>
      </main>
    </div>
  );
}
