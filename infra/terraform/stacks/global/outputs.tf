output "ecr_registry" {
  description = "The registry the pipeline pushes to (MICROLIFT_ECR_REGISTRY in Jenkins)."
  value       = "${local.account_id}.dkr.ecr.${var.region}.amazonaws.com"
}

output "ecr_repositories" {
  description = "Image repository URL per service."
  value       = { for name, repository in aws_ecr_repository.service : name => repository.repository_url }
}

output "audit_bucket" {
  description = "Where the audit trail's log files are kept."
  value       = aws_s3_bucket.audit.id
}

output "audit_trail_arn" {
  description = "The account's audit trail."
  value       = aws_cloudtrail.audit.arn
}
