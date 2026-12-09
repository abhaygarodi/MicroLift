# Terraform

Everything MicroLift runs on in AWS is described here. Region `ap-south-1` (Mumbai).

| Folder | What it creates | Changes |
|---|---|---|
| `bootstrap/` | The bucket that holds every module's state, and its KMS key | Once |
| `stacks/global/` | Account safety settings, the audit trail, the budget emails, the image repositories | Rarely |
| `stacks/tools/` | Jenkins, SonarQube, Nexus (Phase 2, not written yet) | |
| `envs/staging/`, `envs/prod/` | Network, EKS, RDS, Redis, RabbitMQ, buckets, load balancer (Phase 8, not written yet) | |

`modules/` will hold the pieces the environments share.

## What it costs

| Module | Monthly cost (list prices) |
|---|---|
| `bootstrap` | About $1: one KMS key, a few kilobytes in S3 |
| `stacks/global` | About $2–3: two KMS keys, the trail's log files, image storage (about $0.10 per GB) |

These are estimates from AWS list prices; the bill is the authority. Free:
- the budget;
- the first trail of management events;
- the public-access block;
- default disk encryption;
- the metadata defaults;
- the password policy;
- the external-access analyzer;
- basic image scanning.

## Signing in

Nobody shares a password or an access key. Sign in to the AWS console in your browser as
your IAM user, then hand that sign-in to the command line:

```bash
aws login --profile microlift --region ap-south-1
```

The sign-in lasts up to 12 hours. `tf.sh` reads it through the AWS CLI, which renews the
15-minute credentials it hands to Terraform. An SSO or access-key profile works too: set
`AWS_PROFILE`. Jenkins on EC2 sets no profile and uses its instance role.

## Running it

Everything goes through `tf.sh`. It runs Terraform 1.17 and the AWS CLI, as user 10001, in an
image built from the two images pinned in `ci/scripts/tools.sh` (see `Dockerfile`). Nothing
needs installing apart from Docker, and the AWS CLI for signing in. Providers are downloaded
once into each module's `.terraform` folder.

```bash
infra/terraform/tf.sh whoami                  # which account and user it will act as
infra/terraform/tf.sh bootstrap plan          # shows what would change; saves the plan
infra/terraform/tf.sh bootstrap apply         # applies exactly that plan
infra/terraform/tf.sh stacks/global output    # any other Terraform command
```

`apply` only applies a plan saved by `plan`, so what was read is what happens.

### First time, in this order
1. `bootstrap`: `plan`, read it, then `apply`. The state bucket does not exist yet, so the
   state stays on this machine during the run. After the apply, `tf.sh` moves it into the new
   bucket and deletes the local copy.
2. `stacks/global`: copy `terraform.tfvars.example` to `terraform.tfvars` (git-ignored) and
   put in the email addresses for the budget, then `plan`, read it, and `apply`. The
   addresses can also come from `TF_VAR_alert_emails`. AWS sends each address nothing until
   a threshold is crossed.

## State

- **Location:** each module's state is `<module>/terraform.tfstate` in the bucket
  `microlift-tfstate-<account id>`.
- **Locking:** a lock file next to it stops two runs at once (S3 locking, no DynamoDB table).
- **Encryption:** objects are encrypted with the key `alias/microlift-terraform-state`. The
  bucket refuses unencrypted connections, TLS older than 1.2, and uploads that ask for a
  different encryption.
- **History:** versions are kept so an earlier state can be restored. A replaced version is
  deleted after 90 days, but the newest 20 are always kept.

## What `stacks/global` sets

| Setting | Why |
|---|---|
| S3 public access blocked for the whole account | No bucket can be made public by mistake. Public pictures will be served by CloudFront from a private bucket. |
| New EBS disks encrypted | Covers every disk created later in the home region |
| New EC2 instances need IMDSv2, 2 hops | Stops the old metadata service from being used to steal instance credentials. Containers on an instance (Jenkins agents) can still reach it. |
| IAM password policy | Only applies to IAM users with a password |
| IAM Access Analyzer (account) | Reports anything shared outside the account |
| CloudTrail in every region, with file validation | Every action in the account is recorded. Logs are encrypted with `alias/microlift-audit` and kept for 365 days in `microlift-audit-<account id>`. |
| Monthly budget | Emails at 50%, 80% and 100% of `monthly_budget_usd` (default $50), and when the month is forecast to go over |
| ECR repository per service (`microlift/<service>`) | Tags cannot be overwritten (they are commit IDs). Each push is scanned. Images are encrypted with `alias/microlift-images`. The newest 300 tagged images are kept. Untagged items, such as the SBOM attached to each image, are left alone. |

## Checks

`ci/scripts/check-terraform.sh` runs in the pipeline and needs no AWS account. It checks:
- `terraform fmt`;
- that each module sets up with the provider versions in its `.terraform.lock.hcl` and is
  valid;
- Trivy's misconfiguration checks, which fail on HIGH or CRITICAL findings.

Lock files list provider checksums for Linux, macOS and Windows. After changing a provider
version, regenerate them with `terraform providers lock -platform=linux_amd64
-platform=linux_arm64 -platform=darwin_amd64 -platform=darwin_arm64 -platform=windows_amd64`.

Results on 2026-12-09:
- `bootstrap` and `stacks/global` are formatted and valid with AWS provider 6.75.0.
- Trivy found no HIGH or CRITICAL misconfiguration. The first run found one, DS-0002 (HIGH):
  the tool image ran as root. It now runs as user 10001.
- Each gate fails on a planted problem (exit 1 or 3):

  | Planted problem | Result |
  |---|---|
  | `block_public_acls = false` on the state bucket | AWS-0086 (HIGH) |
  | A misaligned line | `terraform fmt` diff |
  | A misspelt argument | `Unsupported argument` from `validate` |

- The sign-in bridge was tried with AWS's published example keys, which are not real. AWS
  answered `InvalidClientTokenId` to both the CLI and Terraform's provider, so the credentials
  did reach AWS through `credential_process`. A real sign-in is the remaining step.

Findings below the gate, checked and accepted:

| Finding | Why it stays |
|---|---|
| AWS-0062 (MEDIUM): IAM passwords do not expire | NIST SP 800-63B advises against forced periodic changes. The one IAM user has MFA. |
| AWS-0089 (LOW): no access logging on the state and audit buckets | Only Terraform and CloudTrail use them. Logging would need a third bucket. CloudTrail data events for the state bucket are an option if needed. |
| AWS-0162 (LOW): the trail is not also sent to CloudWatch Logs | CloudWatch alarms on the trail belong to monitoring (Phase 9), where the cost of ingestion is weighed. |
| DS-0026 (LOW): no `HEALTHCHECK` in the tool image | It runs one command and exits; it is not a service. |

## Not covered yet
- **GuardDuty and Security Hub.** They cost money per event and resource; decide before
  turning them on.
- **Route 53 and SES.** They need the domain name.
- **The Jenkins role allowed to push to ECR (Phase 2).** `tf.sh`'s container runs as user
  10001. On a Linux Jenkins agent that user must be able to write the workspace; this is set
  up with the agent.
