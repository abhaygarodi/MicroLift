# 0010 - Campaign go-live and delete rules kept by the campaign service

**Status:** Accepted | **Date:** 2026-12-08

## Context
Two rules about campaigns were kept only by the administrator screens of the web app:

- a campaign may go live only once its beneficiary's identity document has been accepted;
- a campaign that has received money may not be deleted, because donations, payouts and the
  reconciliation refer to it.

Anyone calling the API directly with an administrator's token could skip both. The identity
check status belongs to the auth service; the campaign and its raised total belong to the
campaign service.

## Decision
- **Identity check at approval: a synchronous question, asked with the administrator's
  token.** When a campaign moves to `ACTIVE` from any other status, the campaign service asks
  the auth service `GET /internal/users/{id}/identity` and approves only if the answer is
  `VERIFIED`. The call passes on the approving administrator's access token, and the auth
  service answers administrators only. The answer holds the role and identity-check status,
  never contact details.
- **Fail closed.** If the auth service cannot answer (timeout after 2 s to connect or 5 s to
  read, refused connection, error status), approval fails with `502` and the campaign stays as
  it was. If the account no longer exists, approval fails with `409`. Nothing goes live on a
  guess.
- **Only the move to `ACTIVE` asks.** Rejecting, taking down, completing, or saving an
  already-live campaign again never calls the auth service, so an administrator can always
  stop a campaign, even when the auth service is down.
- **Delete under a row lock.** Deleting reads the campaign with `SELECT ... FOR UPDATE` and
  refuses with `409` if its raised total is above zero. A donation being counted at the same
  moment is put in order with the delete: either it is counted first and the delete is
  refused, or the delete goes first and the donation falls into the gap described below. A
  delete can never read a total of zero that a donation has already raised. The answer
  tells the administrator to take the campaign down instead, which stops donations and keeps
  its records.
- **`/internal/**` stays off the gateway.** The gateway has no route for it; a test checks
  that `GET /internal/users/{id}/identity` answers `404` there, even for an administrator.

Not chosen: copying each user's identity status into the campaign service from
`user.kyc.*` events. It would let approval work while the auth service is down, but it adds a
second copy that can lag behind a rejection, for a rare action an administrator can retry.
This can be revisited if approvals become frequent.

## Consequences
- Approving a campaign depends on the auth service being up. The web app shows the `502`
  message and the administrator retries.
- The web app's administrator screens keep their own checks to explain why a button is
  missing. The services are now the authority, and the screens show the service's message if
  the two ever disagree.
- One gap remains for delete: a donation already captured whose event has not yet reached
  the campaign service (raised total still zero) does not block the delete. The money stays
  in the donation ledger; the campaign service logs the event as having no campaign, and the
  nightly reconciliation reports it as `CAMPAIGN_UNKNOWN`. A campaign can take donations only
  while `ACTIVE`, so the window is only open for a campaign deleted while live.
