# 0011 - Content Security Policy with partially prerendered pages

**Status:** Accepted | **Date:** 2026-12-08

## Context
The web app's pages are partially prerendered (Next.js Cache Components). A static shell is
built ahead of time, and the parts that depend on the request are streamed into it. Until now
the Content Security Policy blocked framing, plug-ins and `<base>`, but not scripts. An
injected `<script>` or inline event handler would have run with the user's session.

The policy Next.js documents is a nonce with `'strict-dynamic'`. Next.js puts the nonce on the
scripts it renders for a request. The shell, however, is built when there is no request and
no nonce. Measured on our build: on a partially prerendered page, the shell's script files
and one inline script carry no nonce, while everything streamed per request does. The three
fully static pages (404, global error, forgot password) carry none at all. With `'strict-dynamic'`
those pages would never start. The Next.js documentation also states that partial
prerendering and nonces do not combine.

## Decision
- **`script-src 'self' 'nonce-…' <build-time hashes> https://checkout.razorpay.com`**, with no
  `'strict-dynamic'` and no `'unsafe-inline'` or `'unsafe-eval'`.
  - The nonce is 128 random bits, new for every page answer. It is set by `src/proxy.ts` on
    the request (so Next.js applies it) and on the response.
  - The build-time hashes are the SHA-256 of every inline script in the prerendered HTML
    under `.next/server/app`. They are read once when the server handles its first page, so
    every build and container image carries its own list. Each hash allows only that exact
    script text, which Next.js wrote at build time.
  - Script files may come from this site (Next.js chunks) or from Razorpay's checkout.
- **Other directives:** `default-src 'self'`; pictures and `fetch` also to `STORAGE_ORIGINS`
  (the storage server or CDN, set per environment); `connect-src` also to Razorpay's error
  reporting; `frame-src` Razorpay only; `form-action 'self'`, `base-uri 'self'`,
  `object-src 'none'`, `frame-ancestors 'none'`. Styles may be inline because React writes
  style attributes; styles cannot run code.
- **API answers** keep the short fixed policy from `next.config.ts`; they are JSON, not pages.
- **Zod runs `jitless`**, so it does not probe `new Function`, which the policy refuses and
  the browser would report.
- **Checked by the browser tests.** Every Playwright journey fails if the browser reports a
  violation in one of the site's pages. With Razorpay keys the donor journey opens the real
  checkout under the policy.

Not chosen:
- `'unsafe-inline'` for scripts: it would let any injected inline script run.
- Turning off Cache Components so every page renders per request: it would give up
  prerendering for all pages to make the policy simpler.
- Next.js's experimental SRI: it covers script files, not the inline scripts that are the
  problem here.

## Consequences
- The policy header is about 2 KB, most of it hashes (30 on the current build).
- Script files from this site are allowed by origin rather than by nonce. That is safe while
  nothing else on this origin serves JavaScript. API answers are JSON, sent with `nosniff`,
  and files redirect to the storage origin, which is not allowed for scripts.
- A page that is prerendered and later regenerated while the server runs would carry new
  inline scripts that are not in the list. No page does that today. If one ever does
  (`revalidate`, `use cache` in the shell), the browser tests show it as a violation.
- Upgrading Next.js or React may change how much of a page carries the nonce. The
  violation check in the browser tests is what keeps the policy honest.
- Violations are not yet reported to a collector; a `report-to` endpoint comes with the
  monitoring stack (Phase 9).
