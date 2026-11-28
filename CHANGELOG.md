# Changelog

All notable changes are recorded here. The format follows
[Keep a Changelog](https://keepachangelog.com/) and versions follow
[Semantic Versioning](https://semver.org/).

## [Unreleased]

### Security
- Public registration can no longer create administrator accounts.
- Removed the accounts that were seeded with fixed passwords at every start; the first
  administrator is now created from environment variables.
- KYC upload endpoints now require a login.
- Removed the unauthenticated `/api/campaigns/fix-legacy-images` endpoint.
- Removed fallback values for the token signing key and database password; services refuse
  to start without them.
- Removed committed credentials, uploaded files, logs and IDE metadata from the tree.

### Changed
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
