# Files

Campaign pictures, identity (KYC) documents and campaign verification documents are kept by
the media service. It stores the bytes in object storage that speaks the S3 protocol and
keeps one row per file in its own database (`microlift_media`). Nothing is written to a
service's disk and no uploaded file ever belongs in the repository.

## Two kinds of file

| Purpose | Kind | Who can open it | Accepted | Limit |
|---|---|---|---|---|
| `CAMPAIGN_IMAGE` | public | anyone | PNG, JPEG, GIF, WebP | 5 MB |
| `KYC_DOCUMENT` | private | the owner and administrators | PNG, JPEG, GIF, WebP, PDF | 10 MB |
| `CAMPAIGN_DOCUMENT` | private | the owner and administrators | PNG, JPEG, GIF, WebP, PDF | 10 MB |

Public and private files live in two separate buckets. Both buckets refuse every request
that does not carry a valid signature; a file is only ever reached through a link the media
service signed.

## Uploading

The file goes from the browser straight to storage. It does not pass through the gateway or
the media service.

1. **Announce.** `POST /api/media/uploads` with `purpose`, `contentType` and `sizeBytes`.
   The service checks the type and size against the table above and answers `201` with a
   `fileId`, an `uploadUrl`, the `method` (`PUT`) and the `headers` to send.
2. **Send.** `PUT` the bytes to `uploadUrl` with those headers. The link is valid for 10
   minutes and only for that type and exactly that size; storage answers `403` to anything
   else.
3. **Complete.** `POST /api/media/uploads/{fileId}/complete`. The service looks at what
   arrived: the size must match and the first bytes must be the announced kind of file
   (a renamed `.exe` is not a PNG). Only then is the file usable. The answer carries its
   address in `url`.

An upload that is announced and never completed is removed after 24 hours, together with
anything it left in storage. One user can have 20 unfinished uploads at a time.

`POST /api/media/upload` (multipart, one request, optional `purpose`) still exists for the
current web app. The same checks apply; the bytes pass through the service. New clients use
the three steps.

## Reading a public file

`GET /api/media/files/{fileId}` needs no login and answers `302` to where the file is right
now: a signed link valid for an hour, or the CDN address when `STORAGE_PUBLIC_CDN_URL` is
set. The address `/api/media/files/{fileId}` itself never changes, so it is what campaigns
store and pages use in `<img>`.

## Reading a private document

`GET /api/media/documents/{fileId}` with a token answers with a link valid for 5 minutes.

- Only the owner and administrators get one. To anyone else the document does not exist
  (`404`), so the answer does not reveal which IDs are real.
- Every link handed out is written to `file_access_log` (who, with which roles, when) and
  to the audit log as `DOCUMENT_LINK_ISSUED`. Administrators read the list at
  `GET /api/media/documents/{fileId}/access-log`.
- The link works for that one file until it expires. Changing the path, or dropping the
  signature, gets `403` from storage.

A link is a bearer credential for five minutes: whoever holds it can open the file. That is
why it is short-lived, never stored, and why handing one out is what gets recorded.

## For other services

`GET /internal/media/files/{fileId}` (not routed by the gateway) describes a file: owner,
purpose, status, type and size. It is called with the token of the user who is acting, and
answers only to the owner and administrators.

The auth service asks it before recording a KYC document, and the campaign service before
a campaign refers to a picture or a document. Both go through one shared class
(`MediaFiles` in `microlift-common`), which applies the same rules everywhere:

- The client names a file by any address that ends with its ID. That address is never
  stored. What is stored is the address the media service itself gives the file.
- The file must be finished (`READY`), of the purpose wanted, and uploaded by the user it
  is for or by the administrator acting for them.
- A file that does not exist and a file that belongs to somebody else get the same answer
  (`400`, "was not found").
- If the media service cannot be reached the request fails with `502` and nothing is
  recorded.

Neither service holds storage credentials or ever sees the bytes.

## Storage

| | Local stack and tests | Production |
|---|---|---|
| Store | RustFS 1.0.7 (`storage` in `compose.yaml`) | Amazon S3 |
| Credentials | `STORAGE_ACCESS_KEY`, `STORAGE_SECRET_KEY` in `.env` | the pod's IAM role; no keys |
| Buckets | created at start (`STORAGE_CREATE_BUCKETS=true`) | created by Terraform, encrypted, all public access blocked |

Settings of the media service:

| Variable | Meaning |
|---|---|
| `STORAGE_ENDPOINT` | Where the service reaches storage. Empty for Amazon S3 |
| `STORAGE_PUBLIC_ENDPOINT` | Where browsers reach storage, used in signed links. A link is valid only for the host it was signed for, so this must be the address the browser really uses |
| `STORAGE_REGION` | Default `ap-south-1` |
| `STORAGE_PATH_STYLE` | `true` for RustFS, unset for Amazon S3 |
| `STORAGE_PUBLIC_BUCKET`, `STORAGE_PRIVATE_BUCKET` | Default `microlift-public`, `microlift-private` |
| `STORAGE_PUBLIC_CDN_URL` | If set, public files are served from this address instead of signed links |
| `MEDIA_PUBLIC_BASE_URL` | The public address of the API, used to build file addresses |
| `MEDIA_DOCUMENT_LINK_TTL` | How long a document link lives. Default `5m` |

The tests run against a real RustFS container, so the rules above (wrong type, wrong size,
missing signature, expired link) are proven against storage and not against a mock.

## Uploads from the browser

The web app (`web/`) sends files to storage itself, so storage must accept cross-origin
`PUT` requests from the site's address, and from no other.

- Locally the `storage` container allows `STORAGE_CORS_ALLOWED_ORIGINS` (default
  `http://localhost:<WEB_PORT>`, the web app) through `RUSTFS_CORS_ALLOWED_ORIGINS`.
- On Amazon S3 the same rule is a CORS configuration on both buckets: allowed origin the
  site's address, methods `PUT` and `GET`, header `Content-Type`. It is written with the
  Terraform for the buckets.

## Not built yet

- The bucket CORS rule in Terraform (above).

- Virus scanning of uploads.
- How long identity documents are kept, and deleting them afterwards. That is a legal
  decision the owner must make first (see ADR 0006).
