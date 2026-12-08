variable "gcp_project_id" {
  description = "Google Cloud Project ID hosting PulseNet India control plane."
  type        = string
}

variable "gcp_project_number" {
  description = "Numeric Google Cloud Project Number required for Cloud Billing budget filtering."
  type        = string
}

variable "gcp_billing_account_id" {
  description = "Google Cloud Billing Account ID (XXXXXX-XXXXXX-XXXXXX)."
  type        = string
}

variable "gcp_region" {
  description = "Target Google Cloud region (default asia-south1 Mumbai)."
  type        = string
  default     = "asia-south1"
}

variable "environment" {
  description = "Deployment environment (staging or prod)."
  type        = string
  default     = "staging"

  validation {
    condition     = contains(["staging", "prod"], var.environment)
    error_message = "environment must be either 'staging' or 'prod'."
  }
}

variable "control_plane_image" {
  description = "Immutable Artifact Registry container image reference (with @sha256 digest)."
  type        = string
}

variable "allowed_package_name" {
  description = "Authorized Android packageName for Google Play RTDN webhook ingestion."
  type        = string
  default     = "com.aistudio.pulsenet.kxwrmq"
}

variable "firestore_collection_prefix" {
  description = "Firestore collection prefix for shared multi-replica control-plane persistence."
  type        = string
  default     = "pulsenet"
}

variable "rtdn_oidc_audience" {
  description = "Expected Google Pub/Sub Push OIDC JWT audience URL for /v1/billing/rtdn."
  type        = string
}

variable "rtdn_oidc_email" {
  description = "Expected Google Pub/Sub Push service account email claim for /v1/billing/rtdn."
  type        = string
  default     = ""
}

variable "max_instances" {
  description = "Maximum Cloud Run replica count for cost-capped horizontal scaling."
  type        = number
  default     = 3
}

variable "monthly_budget_inr" {
  description = "Monthly INR budget threshold for Pub/Sub spend alerts and kill-switch triggers."
  type        = number
  default     = 5000
}

variable "enable_cloudsql_postgres" {
  description = "Set true to provision optional Cloud SQL for PostgreSQL 16 alongside Firestore."
  type        = bool
  default     = false
}

variable "cloudsql_tier" {
  description = "Cloud SQL PostgreSQL machine tier (default cost-capped db-f1-micro for staging)."
  type        = string
  default     = "db-f1-micro"
}

variable "cloudsql_disk_size_gb" {
  description = "Initial Cloud SQL SSD storage capacity in GB."
  type        = number
  default     = 10
}

variable "cloudsql_database_name" {
  description = "Primary PostgreSQL database name for PulseNet control plane."
  type        = string
  default     = "pulsenet"
}

variable "enable_monitoring_alerts" {
  description = "Provision Cloud Monitoring /healthz uptime checks and SLO alert policies for Cloud Run."
  type        = bool
  default     = true
}

variable "monitoring_notification_channels" {
  description = "List of Cloud Monitoring notification channel resource IDs (email, PagerDuty, Slack) for SLO alerts."
  type        = list(string)
  default     = []
}


