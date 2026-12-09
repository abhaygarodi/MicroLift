# 13. Terraform state, signing in to AWS, and the account baseline

- Status: Accepted
- Date: 2026-12-09

## Context

The AWS account exists. Before Terraform creates anything that costs real money, four things
have to be settled:
- where Terraform keeps its state;
- how a person, and later Jenkins, proves who they are to AWS;
- how the Terraform version is fixed;
- which account-wide safety settings come first.

The account belongs to one person, who is not an AWS specialist, so the sign-in has to be
simple as well as safe.

## Decision

**State.**
- **Location:** one S3 bucket per account, `microlift-tfstate-<account id>`, created by the
  `bootstrap` module. On its first run, bootstrap keeps its state on the machine, then moves
  it into the bucket it has just created.
- **One state per module:** every root module has its own state object
  (`<module>/terraform.tfstate`), so a change to one stack cannot touch another.
- **Locking:** S3 lock files (`use_lockfile`), not a DynamoDB table. Terraform's S3 backend
  has deprecated the table.
- **Protection:**
  - objects are encrypted with a KMS key of their own;
  - versions are kept for recovery;
  - only TLS 1.2 or newer is accepted;
  - the bucket cannot be destroyed without a code change (`prevent_destroy`).

**Running Terraform.**
- **Pinned versions:** `infra/terraform/tf.sh` runs Terraform and the AWS CLI from images
  pinned by digest. Provider checksums are committed in `.terraform.lock.hcl`.
- **Plans:** `plan` saves the plan, and `apply` applies only that saved plan.
- **Checks:** `ci/scripts/check-terraform.sh` runs in the pipeline. It needs no AWS account.

**Signing in.**
- **No long-lived access keys.** A person signs in to the console as an IAM user with MFA,
  then runs `aws login`. The CLI receives credentials that last 15 minutes and renews them for
  up to 12 hours.
- **Bridge for Terraform:** Terraform's AWS library cannot read an `aws login` session. So
  `tf.sh` gives it a profile whose `credential_process` asks the AWS CLI for the credentials.
  The same works for an SSO or access-key profile.
- **Jenkins** (Phase 2) uses its EC2 instance role.

**Account baseline first**, in `stacks/global`, before any workload:
- S3 public access blocked for the whole account;
- new disks encrypted by default;
- IMDSv2 required for new instances (two hops, so containers on an instance still reach it);
- an IAM password policy;
- the external-access analyzer;
- a CloudTrail trail in every region, with log file validation, an encrypted bucket and
  365-day retention;
- a monthly budget that emails at 50%, 80% and 100% of the limit and when the month is
  forecast to go over;
- the ECR repositories:
  - tags cannot be overwritten;
  - every push is scanned;
  - images are encrypted with a KMS key;
  - the newest 300 tagged images are kept.

**Nothing account-specific in git.** The state bucket's name is worked out at run time from
the signed-in account. The budget email addresses come from a git-ignored `terraform.tfvars`
or `TF_VAR_alert_emails`.

## Consequences

- **Cost:** the baseline costs a few dollars a month, mostly three KMS keys at $1 each.
- **What Terraform needs on a machine:** Docker, plus the AWS CLI for signing in. `tf.sh`
  builds a small image from the two pinned images so that the CLI can hand over the
  credentials.
- **Lifetime of a run:** a sign-in lasts 12 hours at most. A Terraform run cannot outlive it,
  which is long enough for any apply.
- **Accounts:** for now staging and production would share one account. A separate production
  account needs AWS Organizations; that decision is due before `envs/prod` is written.
  - Turning on Organizations, or IAM Identity Center which needs it, moves an account on
    AWS's Free plan to the Paid plan for good.
  - If the account moves to Identity Center, `tf.sh` works unchanged with an SSO profile.
- **Not yet included:** GuardDuty and Security Hub are charged per event and resource, and are
  a separate decision.

## Alternatives considered

- **A DynamoDB lock table.** It is deprecated in Terraform's S3 backend, and the S3 lock file
  does the same job.
- **HCP Terraform (Terraform Cloud) for state and runs.** Another service would hold the state
  and the AWS credentials, and runs beyond the free tier are charged.
- **IAM Identity Center now.** It is the standard for many people and many accounts. Here it
  means more console steps, and it turns on AWS Organizations, which moves a Free-plan account
  to the Paid plan. `aws login` gives the same short-lived credentials for one person.
- **An access key in `~/.aws/credentials`.** It is a long-lived secret on disk that works from
  anywhere until someone deletes it.
