# 15. API versioning in the path

- Status: Accepted
- Date: 2026-12-09

## Context

The plan names `/api/v1` as the API's address. Until now the public API answered at
`/api/<area>/...` (`auth`, `admin`, `campaigns`, `donations`, `payouts`, `media`,
`reconciliation`) with no version, except the payment provider's webhook, which was
registered with Razorpay as `/api/v1/webhooks/razorpay` from the start.

Nothing outside this repository calls the API yet: the only callers are our web app, the
test suites and Razorpay's webhook. Once the site is live, mobile apps, partners or
scripts may call it, and an address change would break them. So the version goes in now,
while the change costs one commit.

Three places hold API addresses besides code: the gateway's routes and rules, the web
app's forwarding route, and the database, where campaign pictures, campaign documents and
KYC documents keep the address the media service gave them.

## Decision

**The version is part of the path: `/api/v1/<area>/...`.** Every public endpoint moves
under it, in each service's controllers, security rules and tests, and in the gateway's
routes and rules. A version in the path, rather than in a header or the media type, shows
in every log line, trace and metric label, can be routed by the gateway with a path
predicate, and can be tried in a browser or with `curl` without extra flags.

**The old addresses are gone, not redirected.** `/api/campaigns/...` and the like answer
404 at the gateway (after the token check) and at the web app. A redirect would hide
callers that still use the old address, and no outside caller exists to need one.

**`v1` is a major version.** Compatible changes stay in `v1`: new endpoints, new optional
request fields, new fields in answers, an endpoint deprecated and removed in a later release.
The pipeline's breaking-change check (`ci/scripts/check-api.sh`, oasdiff) refuses anything
else. A change that cannot be made compatible gets `/api/v2/...` for the endpoints it
affects, routed side by side with `v1`; `v1` is retired after an announced date, once the
gateway's request metrics show no caller left on it.

**Service-to-service calls stay unversioned under `/internal/**`.** The gateway never routes
them and they are not a public contract. They follow the same compatible-change rule,
because during a rolling release an old and a new instance of a service run side by side.

**The web app passes on only the current version.** The browser calls same-origin
`/api/v1/<area>/...`; the forwarding route (`web/src/lib/server/proxy-rules.ts`) accepts only
the `v1` prefix and the listed areas, still refuses the token endpoints and the webhook, and
forwards the path to the gateway unchanged. The web app's own routes (`/api/session`) are not
part of the API and keep their addresses.

**Stored addresses are migrated.** The media service now hands out
`/api/v1/media/files/<id>` and `/api/v1/media/documents/<id>`. Flyway migrations rewrite the
addresses stored before the move (`campaign-service` V3: campaign pictures and documents;
`auth-service` V5: KYC documents), touching only those that contain `/api/media/`, so they
can run on any database and change nothing the second time. The web app recognises only the
versioned form.

## Consequences

- This is a breaking change for every caller, and it is made once, before launch. The
  committed specifications in `docs/api` list the new paths; the web app's API types are
  generated from them.
- Webhook settings at Razorpay do not change.
- Monitoring is unaffected: no dashboard or alert selects by request path.
- [ADR 0009](0009-web-app-sessions-and-api-access.md) still holds; the areas it lists are now
  reached under `/api/v1/`.
- A future `v2` needs a second set of gateway routes, a second prefix in the web app's
  forwarding rules, and both versions in the specifications until `v1` is retired.
