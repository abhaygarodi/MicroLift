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
- Project moved from `microlift-microservices-crowdfunding-main/` to the repository root.
- `docker-compose.yml` reads secrets from `.env` and waits for MySQL to be healthy.
