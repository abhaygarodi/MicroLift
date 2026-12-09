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
  curl -fsS "http://localhost:8080/api-docs/${pair%%:*}" | python -m json.tool --sort-keys --indent 2 > "docs/api/${pair##*:}.json"
done
```

Commit the result together with the code change that caused it.

## Versions

Every public endpoint is under `/api/v1/` (ADR 0015). Compatible changes stay in `v1`; the
pipeline's breaking-change check refuses the rest. Calls between services are under
`/internal/`, which the gateway never routes; they are not in these specifications.

## Known gaps

Long lists come a page at a time: the open and fully funded campaigns and the audit log.
They take `page` (from 0) and `size` (1 to 100) and answer `{items, page, size, totalItems,
totalPages}`. Lists that the administration pages use to look up names (users,
beneficiaries, payable campaigns) and the donations of one campaign or donor are still
whole.

Who may call each endpoint is listed in [docs/security/access-rules.md](../security/access-rules.md).
