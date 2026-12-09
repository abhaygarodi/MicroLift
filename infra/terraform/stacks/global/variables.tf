variable "project" {
  description = "Prefix for every name."
  type        = string
  default     = "microlift"

  validation {
    condition     = can(regex("^[a-z][a-z0-9-]{1,20}$", var.project))
    error_message = "Use 2 to 21 lowercase letters, digits or hyphens, starting with a letter."
  }
}

variable "region" {
  description = "Home region. The audit trail still records every region."
  type        = string
  default     = "ap-south-1"
}

variable "alert_emails" {
  description = "Who gets the budget emails. Kept out of git: set it in terraform.tfvars (git-ignored) or TF_VAR_alert_emails."
  type        = list(string)
  sensitive   = true

  validation {
    condition     = length(var.alert_emails) > 0 && alltrue([for email in var.alert_emails : can(regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$", email))])
    error_message = "Give at least one email address."
  }
}

variable "monthly_budget_usd" {
  description = "Monthly spend, in US dollars, the budget emails are measured against."
  type        = number
  default     = 50

  validation {
    condition     = var.monthly_budget_usd > 0
    error_message = "The budget must be more than zero."
  }
}

variable "services" {
  description = "One image repository per service. Keep in step with deploy/helm/services."
  type        = list(string)
  default     = ["api-gateway", "auth-service", "campaign-service", "donation-service", "media-service", "web"]
}

variable "images_kept" {
  description = "How many tagged images each repository keeps; older ones are deleted."
  type        = number
  default     = 300
}

variable "audit_log_retention_days" {
  description = "How long the audit trail's log files are kept."
  type        = number
  default     = 365
}
