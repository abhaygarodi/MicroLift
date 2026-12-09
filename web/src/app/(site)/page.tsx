import Link from "next/link";
import { Suspense } from "react";
import { FilterChip } from "@/components/filter-chip";
import { CampaignCard, CampaignGridSkeleton } from "@/components/campaign-card";
import { Card, Pill, ProgressBar, buttonClass } from "@/components/ui";
import { CATEGORIES, categoryLabel, categoryPill, daysLeftLabel } from "@/lib/campaigns";
import { MIN_DONATION_PAISE, formatPaise, percentRaised } from "@/lib/money";
import { activeCampaigns, platformTotals } from "@/lib/server/campaigns";

/** The most urgent causes shown on the home page; the first is the featured one. */
const URGENT_COUNT = 6;

const STEPS = [
  {
    title: "Beneficiary applies",
    body: "Students and patients describe their need and upload their ID and the fee letter or medical papers.",
  },
  {
    title: "Our team verifies",
    body: "An administrator checks the documents before a campaign goes live. Nothing is public before that.",
  },
  {
    title: "Donors give small",
    body: "Give from ₹10 by UPI, card or net banking through Razorpay. Small gifts add up to one big outcome.",
  },
  {
    title: "Payouts with two approvals",
    body: "One administrator requests a payout and a different one approves it. Every step is recorded.",
  },
];

const TRUST = [
  { title: "Role-based access", body: "Donors, beneficiaries and administrators each see only what they need." },
  {
    title: "Secure sessions",
    body: "Short-lived sign-in tokens, renewed automatically and never readable by page scripts.",
  },
  {
    title: "Document checks",
    body: "Identity and need are reviewed before a campaign goes live. Documents stay private.",
  },
  {
    title: "Payments by Razorpay",
    body: "Card and UPI details are typed into Razorpay's own window, never into ours.",
  },
];

export default function HomePage() {
  return (
    <>
      <section className="mx-auto flex max-w-[1240px] flex-wrap items-center gap-14 px-5 pt-16 pb-16 sm:px-8 lg:pt-20">
        <div className="min-w-0 flex-[1_1_520px]">
          <span className="inline-flex items-center gap-2 rounded-full bg-brand-soft px-3 py-1.5 text-[13px] font-semibold text-brand-dark">
            <svg
              aria-hidden="true"
              width="14"
              height="14"
              viewBox="0 0 24 24"
              fill="none"
              stroke="currentColor"
              strokeWidth="2.5"
              strokeLinecap="round"
              strokeLinejoin="round"
            >
              <path d="M20 6L9 17l-5-5" />
            </svg>
            Every beneficiary verified by our team
          </span>
          <h1 className="mt-5 text-5xl leading-[1.05] font-bold tracking-[-1.5px] sm:text-6xl">
            Small gifts.
            <br />
            Traceable impact.
          </h1>
          <p className="mt-5 max-w-[540px] text-[19px] leading-relaxed text-muted">
            Fund school fees, textbooks and medical bills for verified people, starting at ₹10. See how much each cause
            has raised, and who checked it.
          </p>
          <div className="mt-8 flex flex-wrap gap-3">
            <Link href="/campaigns" className={buttonClass("primary", "lg")}>
              Browse verified causes
            </Link>
            <Link href="/register?role=BENEFICIARY" className={buttonClass("secondary", "lg")}>
              Request support
            </Link>
          </div>
        </div>
        <Suspense
          fallback={
            <div className="h-[300px] min-w-0 flex-[1_1_420px] animate-pulse rounded-panel border border-line bg-white" />
          }
        >
          <FeaturedCause />
        </Suspense>
      </section>

      <section aria-label="Platform totals" className="bg-ink text-white">
        <div className="mx-auto grid max-w-[1240px] grid-cols-[repeat(auto-fit,minmax(200px,1fr))] gap-8 px-5 py-10 sm:px-8">
          <Suspense fallback={<TotalsFallback />}>
            <Totals />
          </Suspense>
          <Stat value={formatPaise(MIN_DONATION_PAISE)} label="minimum donation" />
          <Stat value="2" label="administrators approve every payout" />
        </div>
      </section>

      <section className="mx-auto max-w-[1240px] px-5 pt-[72px] pb-6 sm:px-8">
        <div className="flex flex-wrap items-end justify-between gap-4">
          <div>
            <h2 className="text-4xl font-bold tracking-[-0.5px]">Urgent, verified needs</h2>
            <p className="mt-2 text-base text-muted">Closest to their deadline first.</p>
          </div>
          <nav aria-label="Filter by category" className="flex flex-wrap gap-2">
            <FilterChip href="/campaigns" label="All" active />
            {CATEGORIES.slice(0, 2).map((category) => (
              <FilterChip key={category} href={`/campaigns?category=${category}`} label={categoryLabel(category)} />
            ))}
          </nav>
        </div>
        <div className="mt-7">
          <Suspense fallback={<CampaignGridSkeleton />}>
            <UrgentCauses />
          </Suspense>
        </div>
      </section>

      <section id="how" className="mx-auto max-w-[1240px] scroll-mt-6 px-5 py-[72px] sm:px-8">
        <h2 className="text-4xl font-bold tracking-[-0.5px]">How MicroLift works</h2>
        <ol className="mt-8 grid grid-cols-[repeat(auto-fit,minmax(240px,1fr))] gap-6">
          {STEPS.map((step, index) => (
            <li key={step.title}>
              <Card className="h-full p-6">
                <div className="flex size-10 items-center justify-center rounded-control bg-brand-soft font-display text-lg font-bold text-brand-dark">
                  {index + 1}
                </div>
                <h3 className="mt-4 mb-2 text-[19px] font-bold">{step.title}</h3>
                <p className="text-[15px] leading-relaxed text-muted">{step.body}</p>
              </Card>
            </li>
          ))}
        </ol>
      </section>

      <section id="trust" className="scroll-mt-6 border-y border-line bg-white">
        <div className="mx-auto flex max-w-[1240px] flex-wrap items-center gap-12 px-5 py-16 sm:px-8">
          <div className="flex-[1_1_420px]">
            <h2 className="text-4xl font-bold tracking-[-0.5px]">Built for trust, not just giving</h2>
            <p className="mt-3.5 text-[17px] leading-relaxed text-muted">
              Beneficiaries never see your card details, a campaign goes live only after its documents are checked, and
              money leaves a campaign only after two administrators agree.
            </p>
          </div>
          <ul className="grid flex-[1_1_420px] grid-cols-1 gap-5 sm:grid-cols-2">
            {TRUST.map((item) => (
              <li key={item.title} className="text-[15px] leading-normal">
                <strong className="block text-base">{item.title}</strong>
                <span className="text-muted">{item.body}</span>
              </li>
            ))}
          </ul>
        </div>
      </section>
    </>
  );
}

function Stat({ value, label }: { value: string; label: string }) {
  return (
    <div>
      <div className="font-display text-4xl font-bold">{value}</div>
      <div className="mt-1.5 text-[15px] text-on-dark">{label}</div>
    </div>
  );
}

function TotalsFallback() {
  return (
    <>
      <Stat value="…" label="raised so far" />
      <Stat value="…" label="causes fully funded" />
    </>
  );
}

async function Totals() {
  const totals = await platformTotals().catch(() => null);
  if (!totals) return <TotalsFallback />;
  return (
    <>
      <Stat value={formatPaise(totals.raisedPaise)} label="raised so far" />
      <Stat
        value={String(totals.fullyFunded)}
        label={totals.fullyFunded === 1 ? "cause fully funded" : "causes fully funded"}
      />
    </>
  );
}

async function FeaturedCause() {
  const featured = (await activeCampaigns(0, URGENT_COUNT).catch(() => null))?.items?.[0];
  return (
    <div className="min-w-0 flex-[1_1_420px] rounded-panel border border-line bg-white p-7 shadow-panel">
      {featured ? (
        <>
          <div className="flex items-center justify-between">
            <span className="text-[13px] font-semibold tracking-[0.8px] text-muted uppercase">Most urgent now</span>
            <span className="text-[13px] font-semibold text-ok">● Live</span>
          </div>
          <h3 className="mt-3.5 mb-1 text-[22px] font-bold">{featured.title}</h3>
          <p className="text-sm text-muted">
            {[featured.location, categoryLabel(featured.category), "Verified"].filter(Boolean).join(" · ")}
          </p>
          <div className="mt-5">
            <ProgressBar
              thick
              percent={percentRaised(featured.raisedAmountMinor, featured.goalAmountMinor)}
              label="Share of the goal raised"
            />
          </div>
          <div className="mt-2.5 flex justify-between text-sm">
            <span>
              <strong className="text-lg">{formatPaise(featured.raisedAmountMinor)}</strong> of{" "}
              {formatPaise(featured.goalAmountMinor)}
            </span>
            <span className="text-muted">{daysLeftLabel(featured.endDate)}</span>
          </div>
          <div className="mt-6 flex items-center justify-between gap-3">
            <Pill className={categoryPill(featured.category)}>{categoryLabel(featured.category)}</Pill>
            <Link href={`/campaigns/${featured.id}`} className={buttonClass("primary")}>
              Give to this cause
            </Link>
          </div>
        </>
      ) : (
        <>
          <span className="text-[13px] font-semibold tracking-[0.8px] text-muted uppercase">How a gift travels</span>
          <ol className="mt-5 flex flex-col gap-3.5 text-sm leading-normal">
            <li>
              <strong>You give from ₹10</strong> through Razorpay.
            </li>
            <li>
              <strong>The campaign total updates</strong> once the payment is confirmed.
            </li>
            <li>
              <strong>Two administrators</strong> approve each payout to the beneficiary.
            </li>
          </ol>
        </>
      )}
    </div>
  );
}

async function UrgentCauses() {
  const campaigns = await activeCampaigns(0, URGENT_COUNT)
    .then((page) => page.items ?? [])
    .catch(() => null);
  if (!campaigns) {
    return <p className="text-muted">The causes could not be loaded right now. Please refresh the page in a moment.</p>;
  }
  if (campaigns.length === 0) {
    return <p className="text-muted">No causes are open for donations right now. Please check back soon.</p>;
  }
  return (
    <div className="grid grid-cols-[repeat(auto-fill,minmax(280px,1fr))] gap-6">
      {campaigns.map((campaign) => (
        <CampaignCard key={campaign.id} campaign={campaign} />
      ))}
    </div>
  );
}
