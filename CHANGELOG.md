# Changelog

All notable changes are recorded here. The format follows
[Keep a Changelog](https://keepachangelog.com/) and versions follow
[Semantic Versioning](https://semver.org/).

## [Unreleased]

### Security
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
