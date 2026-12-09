output "state_bucket" {
  description = "The S3 bucket holding the state of every module."
  value       = aws_s3_bucket.state.id
}

output "state_key_arn" {
  description = "The KMS key the state is encrypted with."
  value       = aws_kms_key.state.arn
}

output "region" {
  description = "The region of the state bucket."
  value       = var.region
}
