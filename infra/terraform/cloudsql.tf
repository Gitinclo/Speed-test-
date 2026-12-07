# Optional Cloud SQL for PostgreSQL 16 (asia-south1) & Server-Side Gemini Decisions Secret Container
# Enable with `-var="enable_cloudsql_postgres=true"` after provisioning DB credentials in Secret Manager.

resource "google_project_service" "sqladmin_api" {
  count              = var.enable_cloudsql_postgres ? 1 : 0
  project            = var.gcp_project_id
  service            = "sqladmin.googleapis.com"
  disable_on_destroy = false
}

# Secret Manager container for Cloud SQL PostgreSQL password (populate out-of-band; never commit plaintext)
resource "google_secret_manager_secret" "cloudsql_db_password" {
  count     = var.enable_cloudsql_postgres ? 1 : 0
  secret_id = "pulsenet-cloudsql-db-password-${var.environment}"
  replication {
    auto {}
  }
  depends_on = [google_project_service.enabled_apis]
}

resource "google_secret_manager_secret_iam_member" "cp_cloudsql_password_access" {
  count     = var.enable_cloudsql_postgres ? 1 : 0
  secret_id = google_secret_manager_secret.cloudsql_db_password[0].id
  role      = "roles/secretmanager.secretAccessor"
  member    = "serviceAccount:${google_service_account.control_plane.email}"
}

# Secret Manager container for server-only Gemini Decisions API key (never exposed to Android clients)
resource "google_secret_manager_secret" "gemini_decisions_api_key" {
  secret_id = "pulsenet-gemini-decisions-api-key-${var.environment}"
  replication {
    auto {}
  }
  depends_on = [google_project_service.enabled_apis]
}

resource "google_secret_manager_secret_iam_member" "cp_gemini_decisions_key_access" {
  secret_id = google_secret_manager_secret.gemini_decisions_api_key.id
  role      = "roles/secretmanager.secretAccessor"
  member    = "serviceAccount:${google_service_account.control_plane.email}"
}

# Least-privilege Cloud SQL Client role on Control Plane SA (still ZERO billing IAM roles)
resource "google_project_iam_member" "control_plane_cloudsql_client" {
  count   = var.enable_cloudsql_postgres ? 1 : 0
  project = var.gcp_project_id
  role    = "roles/cloudsql.client"
  member  = "serviceAccount:${google_service_account.control_plane.email}"
}

resource "google_sql_database_instance" "pulsenet_postgres" {
  count               = var.enable_cloudsql_postgres ? 1 : 0
  name                = "pulsenet-pg-${var.environment}"
  database_version    = "POSTGRES_16"
  region              = var.gcp_region
  deletion_protection = var.environment == "prod"

  settings {
    tier              = var.cloudsql_tier
    availability_type = var.environment == "prod" ? "REGIONAL" : "ZONAL"
    disk_type         = "PD_SSD"
    disk_size         = var.cloudsql_disk_size_gb
    disk_autoresize   = true

    ip_configuration {
      ipv4_enabled = true
      ssl_mode     = "ENCRYPTED_ONLY"
    }

    backup_configuration {
      enabled                        = true
      point_in_time_recovery_enabled = var.environment == "prod"
      start_time                     = "20:30"
    }

    database_flags {
      name  = "log_connections"
      value = "on"
    }

    database_flags {
      name  = "log_disconnections"
      value = "on"
    }
  }

  depends_on = [google_project_service.sqladmin_api]
}

resource "google_sql_database" "pulsenet_db" {
  count    = var.enable_cloudsql_postgres ? 1 : 0
  name     = var.cloudsql_database_name
  instance = google_sql_database_instance.pulsenet_postgres[0].name
}
