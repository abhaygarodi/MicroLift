# One image repository per service. Tags are commit IDs and cannot be overwritten, so an image
# tag always means the same image. Each push is scanned for known vulnerabilities (basic
# scanning, free); the pipeline has already scanned it with Trivy before the push.

resource "aws_ecr_repository" "service" {
  for_each = toset(var.services)

  name                 = "${var.project}/${each.key}"
  image_tag_mutability = "IMMUTABLE"

  image_scanning_configuration {
    scan_on_push = true
  }

  encryption_configuration {
    encryption_type = "KMS"
    kms_key         = aws_kms_key.images.arn
  }
}

resource "aws_kms_key" "images" {
  description             = "Encrypts the ${var.project} container images"
  enable_key_rotation     = true
  deletion_window_in_days = 30
}

resource "aws_kms_alias" "images" {
  name          = "alias/${var.project}-images"
  target_key_id = aws_kms_key.images.key_id
}

# Old tagged images are deleted once a repository holds more than var.images_kept of them.
# Untagged items are left alone: the SBOM attached to each image is one.
resource "aws_ecr_lifecycle_policy" "service" {
  for_each = aws_ecr_repository.service

  repository = each.value.name
  policy = jsonencode({
    rules = [{
      rulePriority = 1
      description  = "Keep the newest ${var.images_kept} tagged images"
      selection = {
        tagStatus      = "tagged"
        tagPatternList = ["*"]
        countType      = "imageCountMoreThan"
        countNumber    = var.images_kept
      }
      action = { type = "expire" }
    }]
  })
}
