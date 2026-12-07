output "control_plane_url" {
  description = "HTTPS URL of the deployed PulseNet Cloud Run control plane."
  value       = google_cloud_run_v2_service.control_plane.uri
}

output "control_plane_service_account" {
  description = "Least-privilege service account attached to Cloud Run (zero billing permissions)."
  value       = google_service_account.control_plane.email
}

output "killswitch_service_account" {
  description = "Isolated service account reserved for the private Pub/Sub spend kill-switch."
  value       = google_service_account.killswitch.email
}

output "billing_alerts_pubsub_topic" {
  description = "Pub/Sub topic receiving Cloud Billing 50%/80%/100% threshold alerts."
  value       = google_pubsub_topic.billing_alerts.id
}

output "tls13_pqc_ssl_policy_id" {
  description = "GCP SSL policy enforcing TLS 1.3 minimum for edge HTTPS termination with hybrid PQC (X25519MLKEM768)."
  value       = google_compute_ssl_policy.pulsenet_pqc_tls13.id
}

output "cloudsql_connection_name" {
  description = "Cloud SQL for PostgreSQL connection name when enable_cloudsql_postgres = true."
  value       = var.enable_cloudsql_postgres ? google_sql_database_instance.pulsenet_postgres[0].connection_name : null
}

output "gemini_decisions_secret_id" {
  description = "Secret Manager secret ID holding the server-side Gemini Decisions API key."
  value       = google_secret_manager_secret.gemini_decisions_api_key.secret_id
}

