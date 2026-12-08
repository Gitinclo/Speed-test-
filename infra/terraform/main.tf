terraform {
  required_version = ">= 1.6.0"

  required_providers {
    google = {
      source  = "hashicorp/google"
      version = "~> 6.0"
    }
  }
}

provider "google" {
  project = var.gcp_project_id
  region  = var.gcp_region
}

locals {
  service_name = "pulsenet-control-plane-${var.environment}"
  apis = [
    "run.googleapis.com",
    "cloudfunctions.googleapis.com",
    "pubsub.googleapis.com",
    "cloudbilling.googleapis.com",
    "billingbudgets.googleapis.com",
    "secretmanager.googleapis.com",
    "firestore.googleapis.com",
    "iam.googleapis.com",
    "compute.googleapis.com",
    "monitoring.googleapis.com",
  ]
}

resource "google_project_service" "enabled_apis" {
  for_each           = toset(local.apis)
  project            = var.gcp_project_id
  service            = each.value
  disable_on_destroy = false
}

# Dedicated least-privilege Service Account for the public Control Plane (ZERO billing IAM roles)
resource "google_service_account" "control_plane" {
  account_id   = "pulsenet-cp-${var.environment}"
  display_name = "PulseNet Control Plane (${var.environment}) — No Billing Access"
  depends_on   = [google_project_service.enabled_apis]
}

# Dedicated isolated Service Account for the private Pub/Sub Spend Kill-Switch
resource "google_service_account" "killswitch" {
  account_id   = "pulsenet-ks-${var.environment}"
  display_name = "PulseNet Spend Kill-Switch (${var.environment}) — Private Pub/Sub Only"
  depends_on   = [google_project_service.enabled_apis]
}

resource "google_project_iam_member" "control_plane_firestore" {
  project = var.gcp_project_id
  role    = "roles/datastore.user"
  member  = "serviceAccount:${google_service_account.control_plane.email}"
}

resource "google_project_iam_member" "killswitch_firestore" {
  project = var.gcp_project_id
  role    = "roles/datastore.user"
  member  = "serviceAccount:${google_service_account.killswitch.email}"
}

# Secret Manager containers (populate secret versions out-of-band; never commit plaintext secrets)
resource "google_secret_manager_secret" "billing_signing_secret" {
  secret_id = "pulsenet-billing-signing-secret-${var.environment}"
  replication {
    auto {}
  }
  depends_on = [google_project_service.enabled_apis]
}

resource "google_secret_manager_secret" "device_provision_token" {
  secret_id = "pulsenet-device-provision-token-${var.environment}"
  replication {
    auto {}
  }
  depends_on = [google_project_service.enabled_apis]
}

resource "google_secret_manager_secret_iam_member" "cp_billing_secret_access" {
  secret_id = google_secret_manager_secret.billing_signing_secret.id
  role      = "roles/secretmanager.secretAccessor"
  member    = "serviceAccount:${google_service_account.control_plane.email}"
}

resource "google_secret_manager_secret_iam_member" "cp_provision_token_access" {
  secret_id = google_secret_manager_secret.device_provision_token.id
  role      = "roles/secretmanager.secretAccessor"
  member    = "serviceAccount:${google_service_account.control_plane.email}"
}

# Composite Firestore index for GET /v1/sync/telemetry structuredQuery
resource "google_firestore_index" "telemetry_device_timestamp" {
  project    = var.gcp_project_id
  database   = "(default)"
  collection = "${var.firestore_collection_prefix}_telemetry_records"

  fields {
    field_path = "deviceKeyId"
    order      = "ASCENDING"
  }

  fields {
    field_path = "recordTimestampMillis"
    order      = "ASCENDING"
  }

  depends_on = [google_project_service.enabled_apis]
}

# Cloud Run v2 Control Plane service (scales to zero, Firestore-backed, fail-closed secrets)
resource "google_cloud_run_v2_service" "control_plane" {
  name     = local.service_name
  location = var.gcp_region
  ingress  = "INGRESS_TRAFFIC_ALL"

  template {
    service_account = google_service_account.control_plane.email

    scaling {
      min_instance_count = 0
      max_instance_count = var.max_instances
    }

    containers {
      image = var.control_plane_image

      ports {
        container_port = 8080
      }

      resources {
        limits = {
          cpu    = "1"
          memory = "256Mi"
        }
      }

      env {
        name  = "NODE_ENV"
        value = "production"
      }
      env {
        name  = "GCP_PROJECT_ID"
        value = var.gcp_project_id
      }
      env {
        name  = "GCP_REGION"
        value = var.gcp_region
      }
      env {
        name  = "FIRESTORE_COLLECTION_PREFIX"
        value = var.firestore_collection_prefix
      }
      env {
        name  = "PULSENET_ALLOWED_PACKAGE_NAME"
        value = var.allowed_package_name
      }
      env {
        name  = "PULSENET_REQUIRE_REGISTERED_KEYS"
        value = "true"
      }
      env {
        name  = "PULSENET_REQUIRE_PAYLOAD_ENCRYPTION"
        value = "false"
      }
      env {
        name  = "PLAY_RTDN_OIDC_AUDIENCE"
        value = var.rtdn_oidc_audience
      }
      env {
        name  = "PLAY_RTDN_OIDC_EMAIL"
        value = var.rtdn_oidc_email
      }
      env {
        name = "PULSENET_BILLING_SIGNING_SECRET"
        value_source {
          secret_key_ref {
            secret  = google_secret_manager_secret.billing_signing_secret.secret_id
            version = "latest"
          }
        }
      }
      env {
        name = "PULSENET_DEVICE_PROVISION_TOKEN"
        value_source {
          secret_key_ref {
            secret  = google_secret_manager_secret.device_provision_token.secret_id
            version = "latest"
          }
        }
      }

      startup_probe {
        http_get {
          path = "/healthz"
        }
        initial_delay_seconds = 3
        timeout_seconds       = 3
        period_seconds        = 10
        failure_threshold     = 3
      }

      liveness_probe {
        http_get {
          path = "/healthz"
        }
        period_seconds    = 30
        timeout_seconds   = 3
        failure_threshold = 3
      }
    }
  }

  depends_on = [
    google_secret_manager_secret_iam_member.cp_billing_secret_access,
    google_secret_manager_secret_iam_member.cp_provision_token_access,
  ]
}

resource "google_pubsub_topic" "billing_alerts" {
  name       = "pulsenet-billing-alerts-${var.environment}"
  depends_on = [google_project_service.enabled_apis]
}

resource "google_billing_budget" "monthly_inr_cap" {
  billing_account = var.gcp_billing_account_id
  display_name    = "PulseNet ${upper(var.environment)} Monthly Cap (${var.monthly_budget_inr} INR)"

  budget_filter {
    projects = ["projects/${var.gcp_project_number}"]
  }

  amount {
    specified_amount {
      currency_code = "INR"
      units         = tostring(var.monthly_budget_inr)
    }
  }

  threshold_rules {
    threshold_percent = 0.5
  }
  threshold_rules {
    threshold_percent = 0.8
  }
  threshold_rules {
    threshold_percent = 1.0
  }

  all_updates_rule {
    pubsub_topic = google_pubsub_topic.billing_alerts.id
  }

  depends_on = [google_project_service.enabled_apis]
}

# Edge HTTPS SSL Policy enforcing TLS 1.3 minimum (Google Frontend negotiates X25519MLKEM768 hybrid PQC automatically)
resource "google_compute_ssl_policy" "pulsenet_pqc_tls13" {
  name            = "pulsenet-pqc-tls13-${var.environment}"
  description     = "Enforces TLS 1.3 minimum and modern AEAD suites for PulseNet edge termination with GFE hybrid ML-KEM-768 PQC."
  profile         = "RESTRICTED"
  min_tls_version = "TLS_1_3"
  depends_on      = [google_project_service.enabled_apis]
}
