# 0006 - Storage of media and identity documents

**Status:** Accepted | **Date:** 2026-11-27

## Context
Version 1 wrote uploads to local disk in three different ways, kept identity documents in the
same open store as campaign images, and committed uploaded files to git.

## Decision
- Uploads go directly from the browser to Amazon S3 using short-lived presigned URLs. The
  media service stores object keys, never URLs.
- Public campaign images are served from a private bucket through CloudFront.
- Identity and verification documents live in a separate bucket encrypted with KMS. They are
  served only through links valid for a few minutes, issued after an owner-or-administrator
  check, and every access is written to an audit log.
- Uploaded files are never stored in the repository.

## Consequences
File bytes no longer pass through the gateway. Which identity documents may be collected and
for how long is a legal question the owner must settle before launch.
