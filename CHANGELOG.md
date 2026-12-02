# Changelog

All notable changes are recorded here. The format follows
[Keep a Changelog](https://keepachangelog.com/) and versions follow
[Semantic Versioning](https://semver.org/).

## [Unreleased]

### Security
- Email verification: registration emails a single-use confirmation link;
  `POST /api/auth/verify-email` confirms the address and `emailVerified` is reported at
  sign-in.
- Password reset by emailed link (`forgot-password`, `reset-password`) and password change
  for signed-in users. Both sign out every device and tell the user by email. The answer to
  `forgot-password` never reveals whether an address has an account.
- Administrator audit trail: KYC decisions, account deletions, KYC document views, campaign
  approvals and deletions and payout actions are recorded with the actor. The auth service
  stores its entries in `audit_events` and serves them at `GET /api/admin/audit`.
- Sessions: sign-in returns a refresh token (stored only as a hash) next to the access
  token. `POST /api/auth/refresh` rotates it; reusing an old one ends the whole session.
  `POST /api/auth/logout` cancels the access token at once and ends the session.
- Cancelled access tokens are listed in Redis and refused by the gateway. Deleting an
  account cancels all of its tokens.
- Five failed sign-ins for an email address lock it for 15 minutes (`429`).
- The gateway rate-limits every route, with a much smaller budget for sign-in,
  registration and token renewal.
- Every service now checks the caller. Campaign, donation and media endpoints, which
  accepted any request, require a valid access token and enforce roles and ownership.
  See `docs/security/access-rules.md`.
- Access tokens are RS256 JWTs signed with a private key that only the auth service holds
  (`JWT_PRIVATE_KEY`); other services verify them with its published public key. Tokens
  carry the user ID, roles and KYC status, and no longer the email. The shared HMAC secret
  (`JWT_SECRET`) and the jjwt library are gone.
- The gateway refuses any request without a valid token except a short list of public
  paths, and answers CORS itself for the web app's address only.
- Users can act only on their own campaigns, donations, payouts and KYC. Campaign approval,
  deletion and payouts are for administrators.
- The funds update between services moved to `/internal/campaigns/{id}/funds`, which the
  gateway does not route. `PUT /api/campaigns/{id}/add-funds` is removed.
- Anonymous donors stay hidden from everyone but themselves and administrators;
  verification documents and unapproved campaigns are hidden from the public; another
  user's profile shows the name only.
- Login gives the same answer, in the same time, for a wrong password and an unknown email.
- Uploading a new KYC document resets the account to unverified until it is reviewed.
- User responses no longer contain the password hash or security internals.
- Removed `POST /api/donations`, which recorded a successful donation with no payment.
- Uploaded files are stored under generated names; file names can no longer escape the
  upload folder, and only images and PDFs are accepted.
- A missing or invalid token is answered with 401 and a missing role with 403.
- Public registration can no longer create administrator accounts.
- Removed the accounts that were seeded with fixed passwords at every start; the first
  administrator is now created from environment variables.
- KYC upload endpoints now require a login.
- Removed the unauthenticated `/api/campaigns/fix-legacy-images` endpoint.
- Removed fallback values for the token signing key and database password; services refuse
  to start without them.
- Removed committed credentials, uploaded files, logs and IDE metadata from the tree.

### Added
- Mailpit in the local stack: every email is caught and readable at http://localhost:8025.
- `V3__email_verification_password_reset_audit.sql` in the auth service.
- Redis in the local stack (`redis:7-alpine`, no persistence) for cancelled tokens,
  failed-login counts and request counters.
- `V2__refresh_tokens.sql` in the auth service.
- Access-rule tests: each service is called on every endpoint as an anonymous caller, a
  donor, the owner, another user and an administrator, and as holders of expired, forged
  and foreign tokens. Gateway security tests cover public paths, token checks and CORS.
- Checkstyle runs in every build and fails it on a violation (`backend/config/checkstyle`).
- OpenAPI specifications committed under `docs/api`.
- `microlift-common` module shared by the servlet services: one error format (RFC 9457
  problem details), input validation and OpenAPI documentation.
- API documentation: each service publishes `/v3/api-docs`, and the gateway serves one
  Swagger UI for all of them at `/swagger-ui.html`.
- Request validation on every endpoint, reported field by field with HTTP 400.
- API integration tests that call each running service over HTTP against MySQL 8.4.
- Flyway migrations own the database schema of the auth, campaign and donation services
  (`V1__baseline.sql` each); Hibernate now only validates it.
- Integration tests that start each service against an empty MySQL 8.4 in a container and
  prove the migrations, constraints and repositories.

### Changed
- Missing resources return 404 and state conflicts 409 instead of 500 or 403.
- A donation is rolled back if the campaign total cannot be updated.
- Removed dead code: `DonorController`, `UserService`, the S3 stubs, `/api/campaigns/all`.
- Enum columns are text with CHECK constraints instead of MySQL native enums.
- Backend moved to Spring Boot 4.1.3, Spring Cloud 2025.1.5 and Java 21 for every service,
  with one parent POM and a Maven wrapper.
- Eureka discovery server removed; the gateway uses explicit routes to each service.
- OpenFeign replaced by `RestClient` with connect and read timeouts.
- Local stack runs MySQL 8.4 with one schema and one database user per service.
- One shared backend Dockerfile; containers run as a non-root user and report health.
- Per-service wildcard CORS removed; only the gateway answers cross-origin requests.
- Token filter no longer prints user emails to the log.
- Project moved from `microlift-microservices-crowdfunding-main/` to the repository root.
- `docker-compose.yml` reads secrets from `.env` and waits for MySQL to be healthy.
