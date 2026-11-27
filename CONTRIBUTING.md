# Contributing

## Branches

- `main` is protected: changes arrive by pull request with a review and a green pipeline.
- Work on short-lived branches named `feature/<topic>`, `fix/<topic>` or `chore/<topic>`.
- `v2` is the integration branch for the enterprise rebuild until it replaces `main`.

## Commits

Use [Conventional Commits](https://www.conventionalcommits.org/):

```
<type>(<optional scope>): <summary in the imperative, under 72 characters>
```

Types: `feat`, `fix`, `docs`, `refactor`, `test`, `build`, `ci`, `chore`, `perf`, `revert`.
Scopes are service or area names: `auth`, `campaign`, `donation`, `media`, `gateway`, `web`, `infra`.

## Pull requests

- Keep them small enough to review in one sitting.
- Fill in the template, especially **How it was verified**.
- A change is done when it runs, its tests pass in CI, quality gates are green and its docs are updated.

## Versions

Releases follow [Semantic Versioning](https://semver.org/) and are recorded in `CHANGELOG.md`.

## Decisions

Design decisions are recorded as short documents in `docs/adr/`. Add one when you choose
between real alternatives; supersede an old one rather than editing it.

## Never commit

Secrets, `.env` files, uploaded user files, build output, IDE metadata, or logs.
