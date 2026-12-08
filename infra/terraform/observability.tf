# Cloud Monitoring Uptime Check & SLO Alerting Policies for PulseNet Control Plane
# Pairs with docs/OBSERVABILITY_AND_SLO_BASELINE.md and docs/INCIDENT_RESPONSE_RUNBOOK.md.

locals {
  control_plane_host = replace(google_cloud_run_v2_service.control_plane.uri, "https://", "")
}

resource "google_monitoring_uptime_check_config" "control_plane_healthz" {
  count        = var.enable_monitoring_alerts ? 1 : 0
  display_name = "PulseNet Control Plane /healthz (${var.environment})"
  timeout      = "10s"
  period       = "60s"

  http_check {
    path         = "/healthz"
    port         = 443
    use_ssl      = true
    validate_ssl = true
  }

  monitored_resource {
    type = "uptime_url"
    labels = {
      project_id = var.gcp_project_id
      host       = local.control_plane_host
    }
  }

  content_matchers {
    content = "\"status\":\"ok\""
    matcher = "CONTAINS_STRING"
  }

  depends_on = [
    google_project_service.enabled_apis,
    google_cloud_run_v2_service.control_plane,
  ]
}

resource "google_monitoring_alert_policy" "control_plane_uptime_failure" {
  count        = var.enable_monitoring_alerts ? 1 : 0
  display_name = "PulseNet Control Plane Uptime Failure (${var.environment})"
  combiner     = "OR"
  enabled      = true

  notification_channels = var.monitoring_notification_channels

  conditions {
    display_name = "/healthz probe failing across regions"
    condition_threshold {
      filter          = "metric.type=\"monitoring.googleapis.com/uptime_check/check_passed\" AND resource.type=\"uptime_url\" AND metric.label.check_id=\"${google_monitoring_uptime_check_config.control_plane_healthz[0].uptime_check_id}\""
      duration        = "180s"
      comparison      = "COMPARISON_LT"
      threshold_value = 1

      aggregations {
        alignment_period     = "60s"
        per_series_aligner   = "ALIGN_NEXT_OLDER"
        cross_series_reducer = "REDUCE_COUNT_TRUE"
        group_by_fields      = ["resource.label.host"]
      }
    }
  }

  documentation {
    mime_type = "text/markdown"
    content   = "PulseNet Control Plane `/healthz` uptime check failed for >3 minutes. Follow `docs/INCIDENT_RESPONSE_RUNBOOK.md` and `docs/OBSERVABILITY_AND_SLO_BASELINE.md`."
  }

  depends_on = [google_project_service.enabled_apis]
}

resource "google_monitoring_alert_policy" "control_plane_5xx_rate" {
  count        = var.enable_monitoring_alerts ? 1 : 0
  display_name = "PulseNet Control Plane 5xx Spike (${var.environment})"
  combiner     = "OR"
  enabled      = true

  notification_channels = var.monitoring_notification_channels

  conditions {
    display_name = "Cloud Run 5xx responses > 5 per minute for 5 minutes"
    condition_threshold {
      filter          = "metric.type=\"run.googleapis.com/request_count\" AND resource.type=\"cloud_run_revision\" AND resource.label.service_name=\"${local.service_name}\" AND metric.label.response_code_class=\"5xx\""
      duration        = "300s"
      comparison      = "COMPARISON_GT"
      threshold_value = 5

      aggregations {
        alignment_period     = "60s"
        per_series_aligner   = "ALIGN_RATE"
        cross_series_reducer = "REDUCE_SUM"
      }
    }
  }

  documentation {
    mime_type = "text/markdown"
    content   = "Elevated HTTP 5xx rate on `${local.service_name}`. Inspect Cloud Logging structured JSON entries (requestId, route, errorCode) and verify Firestore/Cloud SQL connectivity and Secret Manager bindings."
  }

  depends_on = [
    google_project_service.enabled_apis,
    google_cloud_run_v2_service.control_plane,
  ]
}

resource "google_monitoring_alert_policy" "control_plane_p95_latency" {
  count        = var.enable_monitoring_alerts ? 1 : 0
  display_name = "PulseNet Control Plane p95 Latency > 250ms (${var.environment})"
  combiner     = "OR"
  enabled      = true

  notification_channels = var.monitoring_notification_channels

  conditions {
    display_name = "Cloud Run p95 request latency exceeds 250ms SLO for 5 minutes"
    condition_threshold {
      filter          = "metric.type=\"run.googleapis.com/request_latencies\" AND resource.type=\"cloud_run_revision\" AND resource.label.service_name=\"${local.service_name}\""
      duration        = "300s"
      comparison      = "COMPARISON_GT"
      threshold_value = 250

      aggregations {
        alignment_period     = "60s"
        per_series_aligner   = "ALIGN_PERCENTILE_95"
        cross_series_reducer = "REDUCE_MAX"
      }
    }
  }

  documentation {
    mime_type = "text/markdown"
    content   = "p95 latency exceeded the 250ms SLO target on `${local.service_name}`. Check Firestore query indexes (`telemetry_device_timestamp`), cold starts, and `/v1/runtime/footprint`."
  }

  depends_on = [
    google_project_service.enabled_apis,
    google_cloud_run_v2_service.control_plane,
  ]
}
