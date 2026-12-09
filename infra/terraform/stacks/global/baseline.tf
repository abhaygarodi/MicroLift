# Account-wide safety settings. None of them costs anything.

data "aws_caller_identity" "current" {}
data "aws_partition" "current" {}

locals {
  account_id = data.aws_caller_identity.current.account_id
  partition  = data.aws_partition.current.partition
}

# No bucket in the account can be made public, whatever its own settings say. Public images
# are served through CloudFront from a private bucket (Phase 8).
resource "aws_s3_account_public_access_block" "this" {
  block_public_acls       = true
  block_public_policy     = true
  ignore_public_acls      = true
  restrict_public_buckets = true
}

# Every new disk in the home region is encrypted.
resource "aws_ebs_encryption_by_default" "this" {
  enabled = true
}

# New EC2 instances in the home region only answer the metadata service with a session token
# (IMDSv2). Two hops, so a container on an instance (a Jenkins agent) can still reach it.
resource "aws_ec2_instance_metadata_defaults" "this" {
  http_tokens                 = "required"
  http_put_response_hop_limit = 2
}

# Only matters for IAM users with a password; people sign in through IAM Identity Center.
resource "aws_iam_account_password_policy" "this" {
  minimum_password_length        = 14
  require_lowercase_characters   = true
  require_uppercase_characters   = true
  require_numbers                = true
  require_symbols                = true
  allow_users_to_change_password = true
  password_reuse_prevention      = 24
}

# Reports any resource that is shared outside the account (a bucket, a key, a role).
resource "aws_accessanalyzer_analyzer" "account" {
  analyzer_name = "${var.project}-external-access"
  type          = "ACCOUNT"
}
