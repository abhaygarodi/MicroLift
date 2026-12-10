# Access rules

Who may call what. This table is enforced by code and proven by the `AccessRulesIT` test of
each service, which calls every endpoint as each kind of caller. If you change a rule,
change the test and this page in the same pull request.

## How a request is checked

1. **Gateway.** A short list of public paths passes without a token. Everything else needs
   a valid access token, or the request stops here with `401`.
2. **Service.** Each service verifies the token again with the auth service's public key
   and applies its own rules. No service trusts the gateway or a user ID sent in a request.
3. **Ownership.** Where a rule says "own", the service compares the user ID in the token
   with the owner of the thing being changed.

Access tokens are RS256 JWTs signed by the auth service. They carry the user ID (`sub`),
the roles and the KYC status, and no personal data. `401` means no valid token; `403`
means a valid token that is not allowed to do this.

Callers: **Anyone** (no login), **User** (any signed-in user), **Owner** (the signed-in
user the data belongs to), **Admin**.

## Accounts (auth-service)

| Endpoint | Anyone | User | Owner | Admin |
|---|---|---|---|---|
| `POST /api/v1/auth/register`, `POST /api/v1/auth/login` | yes | yes | yes | yes |
| `GET /api/v1/auth/users/{id}` | no | name only | full profile | full profile |
| `POST /api/v1/auth/update-kyc` | no | no | yes | yes |
| `POST /api/v1/auth/verify-user/{id}` | no | no | no | yes |
| `GET /api/v1/admin/beneficiaries`, `DELETE /api/v1/admin/users/{id}` | no | no | no | yes |
| `GET /api/v1/admin/administrators`, `POST /api/v1/admin/administrators` | no | no | no | yes |

Registration creates donors and beneficiaries only. An administrator is created by another
administrator's invitation: the new account receives an emailed single-use link (valid 24
hours) to choose a password, which the inviting administrator never sees, and the
invitation is recorded in the audit trail. An existing account is never turned into an
administrator this way. A wrong password and an unknown email
get the same answer, and a KYC request for someone else's email gets the same refusal
whether or not that email exists.

A KYC document is accepted only if it is a finished private upload (`KYC_DOCUMENT`) made by
the account's owner, or by the administrator acting for them; the auth service asks the
media service, and keeps the address the media service gives the file. An account that has
not submitted a document cannot be set to `VERIFIED` (`409`). The auth service stores no
files; a document is opened through the media service (below), which records each time.

## Campaigns (campaign-service)

| Endpoint | Anyone | User | Owner | Admin |
|---|---|---|---|---|
| `GET /api/v1/campaigns/active`, `GET /api/v1/campaigns/completed`, `GET /api/v1/campaigns/summary` | yes | yes | yes | yes |
| `GET /api/v1/campaigns/{id}` when active or completed | yes | yes | yes | yes |
| `GET /api/v1/campaigns/{id}` when pending or rejected | not found | not found | yes | yes |
| `POST /api/v1/campaigns` | no | beneficiaries, for themselves | yes | yes |
| `GET /api/v1/campaigns/beneficiary/{id}` | no | no | yes | yes |
| `POST /api/v1/campaigns/{id}/documents`, `GET /api/v1/campaigns/documents/{id}` | no | no | yes | yes |
| `GET /api/v1/campaigns/pending`, `GET /api/v1/campaigns/payable` | no | no | no | yes |
| `POST /api/v1/campaigns/{id}/verify`, `DELETE /api/v1/campaigns/{id}` | no | no | no | yes |

Verification documents are listed only for the owner and administrators, never in the
public view. A campaign's picture must be a public image (`CAMPAIGN_IMAGE`) and its
documents private files (`CAMPAIGN_DOCUMENT`) that the beneficiary, or the administrator
acting for them, uploaded to the media service. Any other address is refused with `400`,
so a campaign page never loads a picture from a place somebody else controls.

An administrator cannot skip two rules about campaigns
([ADR 0010](../adr/0010-campaign-go-live-and-delete-rules.md)):

- a campaign goes live (`ACTIVE`) only once its beneficiary's identity document is accepted,
  otherwise `409`. The campaign service asks the auth service with the administrator's
  token, and answers `502` if it cannot find out. Rejecting or taking down a campaign never
  depends on that question.
- a campaign that has received money is not deleted (`409`); it is taken down instead, so its
  donations, payouts and reconciliation keep their reference.

## Donations and payouts (donation-service)

| Endpoint | Anyone | User | Owner | Admin |
|---|---|---|---|---|
| `POST /api/v1/donations/orders` | no | yes, for themselves; not to their own campaign | yes | yes |
| `POST /api/v1/donations/confirm` | no | no | yes | only their own donations |
| `GET /api/v1/donations/donor/{id}` | no | no | yes | yes |
| `GET /api/v1/donations/campaign/{id}` | no | yes, anonymous donors hidden | yes | yes |
| `POST /api/v1/webhooks/razorpay` | only with the payment provider's signature | — | — | — |
| `GET /api/v1/payouts/beneficiary/{id}` | no | no | yes | yes |
| `GET /api/v1/payouts/campaign/{id}/funds` | no | no | the campaign's beneficiary | yes |
| `POST /api/v1/payouts`, `GET /api/v1/payouts` | no | no | no | yes |
| `PUT /api/v1/payouts/{id}/approve` | no | no | no | yes, but not the administrator who requested it |
| `PUT /api/v1/payouts/{id}/paid`, `PUT /api/v1/payouts/{id}/reject` | no | no | no | yes |
| `GET /api/v1/reconciliation/runs`, `GET /api/v1/reconciliation/runs/{id}`, `POST /api/v1/reconciliation/runs` | no | no | no | yes |

A payout needs two administrators: one requests, a different one approves. A beneficiary
sees the state of their payouts but not which administrator handled them.

A donation is always recorded for the user in the token; a donor ID in the request body is
never trusted. The webhook is the one endpoint that takes no token: the provider cannot
sign in, so the body must carry an HMAC-SHA256 signature made with the webhook secret, and
anything else is answered with `401`. See [payments](../payments.md).

One more endpoint exists for a developer's machine only (`fake-checkout`). It needs a token,
works only when the service runs with the stand-in payment provider, and answers `410 Gone`
otherwise. The stand-in cannot be
switched on under a production profile.

## Media (media-service)

| Endpoint | Anyone | User | Owner of the file | Administrator |
|---|---|---|---|---|
| `GET /api/v1/media/files/{id}` (public files only) | yes | yes | yes | yes |
| `POST /api/v1/media/uploads` | no | yes | yes | yes |
| `POST /api/v1/media/uploads/{id}/complete` | no | no (404) | yes | no (404) |
| `GET /api/v1/media/documents/{id}` (private documents) | no | no (404) | yes | yes |
| `GET /api/v1/media/documents/{id}/access-log` | no | no | no | yes |

Public files (campaign pictures) can be opened by anyone. Private documents (identity and
verification documents) are in a separate bucket and are opened only through a link that
is valid for five minutes, given to the owner or an administrator; to anyone else the
document does not exist. Every link handed out is recorded. A private document asked for
at `/api/v1/media/files/{id}` does not exist either. See [files](../files.md).

## Never reachable from outside

The gateway does not route these, whoever asks:

- `/internal/**` on any service (calls between services). These need the calling user's
  token like everything else, with one exception: `GET /internal/campaigns/raised-totals`
  on the campaign service takes no token. It is called by the nightly reconciliation,
  which acts for no user, and answers only with raised totals, which the public campaign
  pages already show. `GET /internal/users/{id}/identity` on the auth service answers
  administrators only, with a role and an identity-check status,
- `/.well-known/jwks.json` on the auth service (its public keys),
- services by name, and any Actuator endpoint other than health.

## Sessions

| Step | What happens |
|---|---|
| Sign in or register | The answer holds an access token (15 minutes) and a refresh token (14 days). |
| `POST /api/v1/auth/refresh` | The refresh token is exchanged for a new access token and a **new** refresh token. Each refresh token works once. |
| An old refresh token is used again | After a 20-second grace period (two browser tabs renewing together) this means a copy was stolen: the whole session is ended and both parties must sign in again. |
| `POST /api/v1/auth/logout` | The access token in use is cancelled at once and the session of the given refresh token is ended. Other devices stay signed in. |
| An account is deleted | Its sessions end and every access token it holds is cancelled. |

Refresh tokens are 256 random bits, stored only as a SHA-256 hash. Cancelled access tokens
are listed in Redis until they would have expired, and the gateway refuses them. If Redis
is unreachable the gateway lets requests through, so a cancelled access token may work for
up to its remaining lifetime; sessions still end because refresh tokens live in the database.

## Limits on guessing and flooding

| Limit | Default | Setting |
|---|---|---|
| Failed sign-ins per email address before a lockout | 5, then locked for 15 minutes (`429`, `Retry-After`) | `LOGIN_MAX_FAILURES`, `LOGIN_LOCK_WINDOW` |
| Sign-in, registration and renewal requests per client address | 10 at once, refilled at 1 per second | `RATE_LIMIT_LOGIN_BURST`, `RATE_LIMIT_LOGIN_PER_SECOND` |
| Razorpay's payment notifications (`POST /api/v1/webhooks/**`) per sending address | 300 at once, refilled at 100 per second | `RATE_LIMIT_WEBHOOK_BURST`, `RATE_LIMIT_WEBHOOK_PER_SECOND` |
| All other requests per signed-in user, or per address for visitors, for each service | 40 at once, refilled at 20 per second | `RATE_LIMIT_BURST`, `RATE_LIMIT_PER_SECOND` |

Each limit is counted on its own: using up the sign-in budget does not touch the general one,
and the general budget is kept per service (auth, campaigns, donations, media). Razorpay
sends a notification again when it gets `429`, so a notification over its budget arrives
late, not never.

Behind a load balancer set `TRUSTED_PROXY_HOPS=1` on the gateway so the client address is
read from `X-Forwarded-For`; with the default `0` that header is ignored, because a client
could put anything in it.

## Email links

| Endpoint | Who | What it does |
|---|---|---|
| `POST /api/v1/auth/register` | Anyone | Also emails a confirmation link (valid 24 hours). |
| `POST /api/v1/auth/verify-email` | Anyone holding the link | Confirms the address. |
| `POST /api/v1/auth/resend-verification` | Signed-in user | Emails a new confirmation link; the earlier one stops working. |
| `POST /api/v1/auth/forgot-password` | Anyone | Emails a reset link (valid 30 minutes) if the address has an account. The answer is always `202`, so it cannot be used to find out who has an account. |
| `POST /api/v1/auth/reset-password` | Anyone holding the link | Sets a new password and signs out every device. |
| `POST /api/v1/auth/change-password` | Signed-in user, with the current password | Sets a new password and signs out every device. |

Each link holds a single-use token of 256 random bits, stored only as a hash. A link of one
kind cannot be used for the other. At most three emails of each kind go to an address per
hour. After any password change the user is told by email.

Signing in does not yet require a confirmed address; `emailVerified` is reported so the
web app can ask for it. Whether to require it before donating or raising funds is a product
decision still to be made.

## Audit trail

Every administrator action is recorded with who did it, when, and to what: KYC decisions,
account deletions, administrator invitations, each time a KYC document is opened, campaign
approvals and deletions, and every payout request, approval, payment and rejection. Entries hold identifiers and outcomes, never personal data.

- Every service writes its entries to the `microlift.audit` logger, which log shipping keeps.
- The auth service also stores its entries in the `audit_events` table, in the same
  transaction as the action, and serves them to administrators at `GET /api/v1/admin/audit`.

Rows in `audit_events` are only ever inserted. The actor is stored as a number rather than
a link to the account, so the trail outlives the account that acted.
