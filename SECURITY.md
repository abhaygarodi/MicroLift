# Security policy

MicroLift handles donations and identity documents. Please report anything that could put
donors, beneficiaries or their data at risk.

## Reporting a vulnerability

- Use GitHub's private reporting: **Security → Report a vulnerability** on this repository.
- Do **not** open a public issue, and do not include real personal data or live credentials in the report.
- Include what you found, how to reproduce it, and what an attacker could do with it.

We aim to acknowledge a report within 3 working days and to agree a fix timeline within 10.

## Supported versions

Only the latest release on `main` receives security fixes. The legacy v1 code on this branch
is being replaced and must not be exposed to the internet.

## Handling secrets

- No secret is ever committed. Local values live in `.env` (ignored by git); deployed values
  live in AWS Secrets Manager.
- Any credential that reaches git history is treated as compromised and rotated.
