variable "project" {
  description = "Prefix for every name. The state bucket is <project>-tfstate-<account id>."
  type        = string
  default     = "microlift"

  validation {
    condition     = can(regex("^[a-z][a-z0-9-]{1,20}$", var.project))
    error_message = "Use 2 to 21 lowercase letters, digits or hyphens, starting with a letter."
  }
}

variable "region" {
  description = "AWS region for the state bucket and its key."
  type        = string
  default     = "ap-south-1"
}

variable "state_version_retention_days" {
  description = "How long a replaced version of a state file is kept, for recovery."
  type        = number
  default     = 90
}
