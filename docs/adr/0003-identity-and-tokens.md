# 0003 - Identity, tokens and where they are checked

**Status:** Accepted | **Date:** 2026-11-27

## Context
In version 1 only the auth service checked tokens; campaign, donation and media endpoints
were open. Tokens lived in browser `localStorage`, lasted 24 hours and could not be revoked.
Registration accepted the role from the client.

## Decision
- Access tokens are RS256 JWTs valid for 15 minutes, carrying the public ID of the user,
  roles and KYC status. Public keys are published by the auth service (JWKS).
- Refresh tokens are opaque, stored hashed, rotated on every use, with reuse detection.
- The gateway checks signature and expiry and applies rate limits. **Every service checks the
  token again** and enforces roles and ownership itself. No service trusts an identity header.
- The Next.js app is a backend-for-frontend: tokens are held in httpOnly, Secure, SameSite
  cookies. Browser JavaScript never sees a token.
- Public registration creates donors and beneficiaries only. Administrators are created by an
  operator.

## Consequences
A compromised pod cannot forge a user by setting a header. Logout and revocation work.
Cross-origin calls from the browser disappear, which removes most CORS configuration.
