# 0009 - Web app sessions and API access

**Status:** Accepted | **Date:** 2026-12-08

## Context
[ADR 0003](0003-identity-and-tokens.md) decided that the new web app keeps tokens out of
browser JavaScript. This record fixes how: which requests the Next.js server forwards, how a
session is renewed, how cross-site requests are stopped, and which client address the API's
rate limits see. The old app kept a 24-hour token in `localStorage`, called the gateway from
the browser and could not renew a token.

## Decision
- **Next.js 16 App Router as backend-for-frontend.** The browser calls only its own origin.
  `/api/session` (sign in, sign out, who am I) and `/api/session/register` talk to the auth
  service and set the cookies; `/api/<area>/...` forwards to the gateway with
  `Authorization: Bearer` taken from the cookie.
- **Cookies.** `ml_at` (access token, lives until 30 seconds before the token expires),
  `ml_rt` (refresh token) and `ml_user` (name, role, verification state, for rendering).
  All three are `httpOnly`, `Secure` and `SameSite=Lax`. No answer to the browser contains
  a token.
- **Renewal in the proxy.** `src/proxy.ts` runs before pages and API routes. If the access
  cookie is gone and a refresh cookie exists, it renews once and passes the new cookies both
  to the request being handled and back to the browser. A refused refresh token clears the
  session. Parallel requests can renew at once: the auth service accepts a just-replaced
  refresh token for 20 seconds.
- **Forwarding by allow-list.** Only the areas `auth`, `admin`, `campaigns`, `donations`,
  `payouts`, `media` and `reconciliation` are forwarded. Token endpoints (`auth/login`,
  `auth/register`, `auth/refresh`, `auth/logout`) and `v1/webhooks` are not, so a page cannot
  reach them with the user's cookie. Path segments `.`, `..` and backslashes are refused.
  Only a short list of request and response headers is copied; cookies never go upstream.
- **Cross-site writes.** Besides `SameSite=Lax`, a write whose `Origin` is not this site is
  refused with `403`. There is no separate CSRF token.
- **Client address.** The server passes on one address in `X-Forwarded-For`: the entry
  `TRUSTED_PROXY_HOPS` places from the end, which our own load balancer added. The gateway
  reads it with `TRUSTED_PROXY_HOPS=1`. Without this every visitor would share the web
  server's address and one rate-limit budget.
- **Types from the contract.** API types are generated from the committed OpenAPI
  specifications (`openapi-typescript`) and calls go through `openapi-fetch`, so a changed
  endpoint fails the type check.
- **Access token lifetime** stays at 15 minutes, with no longer local exception. The old app,
  which cannot renew, signs its users out when the token ends until it is removed.

## Consequences
- A script injected into a page cannot read or send away a token. It can still act as the
  user while the page is open, so output escaping and, later, a script Content Security
  Policy still matter.
- The web server and the gateway must only be reachable through our load balancer: a client
  that reaches either directly can choose the address it is rate-limited under. The local
  compose stack publishes both ports and accepts this.
- Every API call takes one extra hop through the Next.js server. The server has to scale with
  traffic, and its time-out (10 seconds) bounds every API call.
- Server-rendered pages can read data with the user's token directly, without a browser
  round trip.
- The Content Security Policy for scripts is deferred: with partial prerendering, nonces force
  dynamic rendering of every page, and Razorpay's checkout needs its domains allowed. It is to
  be settled with the security review before launch.
