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

## How it was built (2026-12-05)
- The media service speaks the S3 protocol and nothing else: Amazon S3 in production, and
  an S3-compatible store on a developer's machine and in the tests. That store is RustFS.
  MinIO, the usual choice, stopped publishing community container images, and a store
  without updates is not something to build tests on.
- Two buckets, public and private, both closed to unsigned requests. Public files are
  reached through a stable address on the API that redirects to a signed link, or to the
  CDN once one is configured, so adding CloudFront later changes one setting and no stored
  address.
- An upload link is signed for one type and one exact size. After the upload the service
  reads the stored size and the first bytes itself before the file can be used; what the
  browser claimed is not trusted.
- Other services refer to a file by its address on the API and check it through an internal
  endpoint with the acting user's token. They never hold storage credentials. The auth
  service (KYC documents) and the campaign service (pictures and documents) no longer
  store or serve any file themselves, so no service writes to its own disk.
- KMS encryption, the bucket policies and the CORS rule for browser uploads are part of the
  Terraform for the buckets (AWS phase).

## Consequences
File bytes no longer pass through the gateway. Which identity documents may be collected and
for how long is a legal question the owner must settle before launch.
