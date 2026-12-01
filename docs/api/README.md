# API specifications

One OpenAPI 3 document per service, exported from the running application. They are
committed so that a change to the API shows up in code review as a diff.

| Service | Specification | Live (local stack) |
|---|---|---|
| Accounts and KYC | [auth-service.json](auth-service.json) | http://localhost:8080/api-docs/auth |
| Campaigns | [campaign-service.json](campaign-service.json) | http://localhost:8080/api-docs/campaigns |
| Donations and payouts | [donation-service.json](donation-service.json) | http://localhost:8080/api-docs/donations |
| Media | [media-service.json](media-service.json) | http://localhost:8080/api-docs/media |

Browse all four together in Swagger UI: http://localhost:8080/swagger-ui.html

## Conventions

- Every error is an RFC 9457 problem document (`application/problem+json`) with `status`,
  `title` and `detail`. Validation errors add an `errors` list of `{field, message}`.
- `400` invalid input, `401` missing or invalid token, `403` not allowed, `404` not found,
  `409` conflict with current state.
- Protected endpoints take `Authorization: Bearer <token>`.

## Updating these files

With the local stack running, from the repository root:

```bash
for pair in auth:auth-service campaigns:campaign-service donations:donation-service media:media-service; do
  curl -fsS "http://localhost:8080/api-docs/${pair%%:*}" | python -m json.tool --sort-keys > "docs/api/${pair##*:}.json"
done
```

Commit the result together with the code change that caused it.

## Known gaps

Still to come: `/api/v1` versioning and pagination (with the new web app), and refresh
tokens, logout, email verification and password reset (the rest of the identity phase).

Who may call each endpoint is listed in [docs/security/access-rules.md](../security/access-rules.md).
