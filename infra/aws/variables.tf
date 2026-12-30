variable "name" {
  description = "Prefix for the names of all resources."
  type        = string
  default     = "delivery-platform"
}

variable "region" {
  type    = string
  default = "us-west-2"
}

variable "instance_type" {
  description = "Four JVMs, Kafka, PostgreSQL and Redis together need about 4 GB of memory."
  type        = string
  default     = "t3.large"
}

variable "allowed_cidr" {
  description = "Who may call the APIs, for example your own address as 203.0.113.7/32. The APIs have no login, so do not open them to everyone."
  type        = string

  validation {
    condition     = can(cidrnetmask(var.allowed_cidr)) && var.allowed_cidr != "0.0.0.0/0"
    error_message = "Give an IPv4 range such as 203.0.113.7/32, and not 0.0.0.0/0."
  }
}

variable "github_repository" {
  description = "The repository that may deploy, as owner/name."
  type        = string
}

variable "create_github_oidc_provider" {
  description = "Set to false if this AWS account already has the GitHub Actions identity provider. An account can only have one."
  type        = bool
  default     = true
}
