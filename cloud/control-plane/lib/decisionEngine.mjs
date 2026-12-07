import { redactText } from "./security.mjs";
import { sanitizeTelemetryRecord } from "./store.mjs";

export const GEMINI_DECISIONS_MODEL = "gemini-decision-1";
export const GEMINI_INTERACTIONS_ENDPOINT =
  "https://generativelanguage.googleapis.com/v1beta/interactions";
const ALLOWED_TIERS = new Set(["S", "A", "B", "C", "D", "F"]);

export function scoreToTier(score) {
  if (score >= 92) return "S";
  if (score >= 82) return "A";
  if (score >= 70) return "B";
  if (score >= 55) return "C";
  if (score >= 40) return "D";
  return "F";
}

export function evaluateCalibratedRubric(
  rawRecord,
  { promisedDownloadMbps = 100, slaThresholdPercent = 70, nowMs = Date.now() } = {}
) {
  const rec = sanitizeTelemetryRecord(rawRecord);
  if (!rec) {
    throw new Error("Invalid telemetry record: positive recordTimestampMillis is required.");
  }

  const safePromised = Math.max(1, Number(promisedDownloadMbps) || 100);
  const safeThreshold = Math.min(100, Math.max(10, Math.round(Number(slaThresholdPercent) || 70)));
  const slaFloorMbps = safePromised * (safeThreshold / 100);
  const slaShortfall = rec.downloadMbps < slaFloorMbps;

  const bloat = String(rec.bufferbloatGrade ?? "UNKNOWN").toUpperCase();
  const severeBloat = bloat === "D" || bloat === "F";
  const packetLoss = Math.max(0, Math.min(100, Number(rawRecord.packetLossPercent ?? 0) || 0));

  const downloadRatio = Math.min(1.25, Math.max(0, rec.downloadMbps / safePromised));
  const downloadPts =
    rec.downloadMbps >= 300
      ? 30
      : rec.downloadMbps >= 100
        ? 24 + ((rec.downloadMbps - 100) / 200) * 6
        : rec.downloadMbps >= 35
          ? 15 + ((rec.downloadMbps - 35) / 65) * 9
          : rec.downloadMbps >= 10
            ? 7 + ((rec.downloadMbps - 10) / 25) * 8
            : (rec.downloadMbps / 10) * 7;

  const uploadPts =
    rec.uploadMbps >= 100
      ? 10
      : rec.uploadMbps >= 25
        ? 7 + ((rec.uploadMbps - 25) / 75) * 3
        : rec.uploadMbps >= 10
          ? 4.5 + ((rec.uploadMbps - 10) / 15) * 2.5
          : (rec.uploadMbps / 10) * 4.5;

  const slaRatioBonus = downloadRatio >= 0.9 ? 4 : downloadRatio >= 0.7 ? 0 : -8;

  const pingPts =
    rec.pingMs <= 15
      ? 23
      : rec.pingMs <= 35
        ? 18 + ((35 - rec.pingMs) / 20) * 5
        : rec.pingMs <= 70
          ? 10 + ((70 - rec.pingMs) / 35) * 8
          : rec.pingMs <= 130
            ? 3 + ((130 - rec.pingMs) / 60) * 7
            : 0;

  const jitterPts =
    rec.jitterMs <= 3
      ? 12
      : rec.jitterMs <= 10
        ? 8 + ((10 - rec.jitterMs) / 7) * 4
        : rec.jitterMs <= 25
          ? 3 + ((25 - rec.jitterMs) / 15) * 5
          : 0;

  const bloatPtsMap = { "A+": 15, A_PLUS: 15, A: 13, B: 10, C: 6, D: 2, F: 0 };
  const bloatPts = bloatPtsMap[bloat] ?? 10;
  const lossPts = packetLoss <= 0.1 ? 10 : packetLoss <= 1.0 ? 7 : packetLoss <= 2.5 ? 3 : 0;

  const overallScore = Math.max(
    0,
    Math.min(100, Math.round(downloadPts + uploadPts + slaRatioBonus + pingPts + jitterPts + bloatPts + lossPts))
  );
  const tierGrade = scoreToTier(overallScore);

  const gamingReady =
    rec.pingMs <= 45 &&
    rec.jitterMs <= 15 &&
    packetLoss <= 1.0 &&
    !severeBloat &&
    rec.downloadMbps >= 25 &&
    rec.uploadMbps >= 5;
  const videoCallReady =
    rec.downloadMbps >= 10 &&
    rec.uploadMbps >= 5 &&
    rec.pingMs <= 80 &&
    rec.jitterMs <= 25 &&
    packetLoss <= 2.0;
  const streaming4kReady = rec.downloadMbps >= 35 && packetLoss <= 2.0;
  const slaDisputeRecommended = slaShortfall || severeBloat || packetLoss >= 3.0;

  const category =
    slaDisputeRecommended && slaShortfall
      ? "ISP SLA Shortfall"
      : severeBloat
        ? "Bufferbloat Constrained"
        : overallScore >= 90 && gamingReady
          ? "Ultra-Responsive Link"
          : overallScore >= 75
            ? "Balanced Broadband"
            : overallScore >= 55
              ? "Moderate Congestion"
              : "Degraded Connection";

  const summaryReason = slaShortfall
    ? `Measured ${rec.downloadMbps.toFixed(1)} Mbps down is below the ${safeThreshold}% SLA floor (${slaFloorMbps.toFixed(1)} Mbps).`
    : severeBloat
      ? `Bufferbloat (${bloat}) degrades interactive responsiveness under load.`
      : gamingReady && videoCallReady && streaming4kReady
        ? `Measured ${rec.downloadMbps.toFixed(1)} Mbps down and ${rec.pingMs.toFixed(1)} ms ping pass gaming, video call, and 4K checks.`
        : `Measured ${rec.downloadMbps.toFixed(1)} / ${rec.uploadMbps.toFixed(1)} Mbps at ${rec.pingMs.toFixed(1)} ms ping.`;

  const recommendedAction = slaShortfall
    ? "Export signed PDF evidence and open an ISP SLA dispute ticket."
    : severeBloat
      ? "Enable SQM/CAKE QoS on the router to eliminate queue bufferbloat."
      : !gamingReady
        ? "Switch to 5 GHz/6 GHz Wi-Fi or wired Ethernet to lower latency and jitter."
        : "Link meets target readiness thresholds; continue periodic monitoring.";

  return {
    recordTimestampMillis: rec.recordTimestampMillis,
    overallScore,
    tierGrade,
    category,
    gamingReady,
    videoCallReady,
    streaming4kReady,
    slaDisputeRecommended,
    confidencePercent: 86,
    summaryReason: redactText(summaryReason),
    recommendedAction: redactText(recommendedAction),
    evaluationSource: "LOCAL_CALIBRATED",
    modelUsed: "calibrated-rubric-v1",
    evaluatedAtMillis: nowMs
  };
}

/**
 * Calls Google's Gemini Decisions API (`gemini-decision-1` on `v1beta/interactions`)
 * using a server-side Secret Manager API key and redacted telemetry.
 */
export async function evaluateWithGeminiDecisionsApi({
  rawRecord,
  promisedDownloadMbps = 100,
  slaThresholdPercent = 70,
  apiKey = process.env.GEMINI_API_KEY ?? "",
  fetchImpl = globalThis.fetch,
  endpointUrl = GEMINI_INTERACTIONS_ENDPOINT,
  nowMs = Date.now()
}) {
  const cleanKey = String(apiKey ?? "").trim();
  if (!cleanKey) {
    return {
      ok: false,
      status: 503,
      error: "Server-side GEMINI_API_KEY is not configured in Secret Manager."
    };
  }
  const rec = sanitizeTelemetryRecord(rawRecord);
  if (!rec) {
    return {
      ok: false,
      status: 400,
      error: "Invalid telemetry record: positive recordTimestampMillis is required."
    };
  }

  const safePromised = Math.max(1, Number(promisedDownloadMbps) || 100);
  const safeThreshold = Math.min(100, Math.max(10, Math.round(Number(slaThresholdPercent) || 70)));
  const slaFloorMbps = (safePromised * safeThreshold) / 100;
  const packetLoss = Math.max(0, Math.min(100, Number(rawRecord.packetLossPercent ?? 0) || 0));

  const prompt = [
    "Evaluate this PII-redacted PulseNet network benchmark and return ONLY valid JSON with keys:",
    "overallScore (int 0-100), tierGrade (S|A|B|C|D|F), category (string),",
    "gamingReady (bool), videoCallReady (bool), streaming4kReady (bool),",
    "slaDisputeRecommended (bool), confidencePercent (int 0-100),",
    "summaryReason (1 concise sentence), recommendedAction (1 concise sentence).",
    `Telemetry: downloadMbps=${rec.downloadMbps}, uploadMbps=${rec.uploadMbps}, pingMs=${rec.pingMs},`,
    `jitterMs=${rec.jitterMs}, loadedDownloadPingMs=${rec.loadedDownloadPingMs},`,
    `loadedUploadPingMs=${rec.loadedUploadPingMs}, bufferbloatGrade=${rec.bufferbloatGrade},`,
    `packetLossPercent=${packetLoss}, networkType=${rec.networkType},`,
    `ispPromisedMbps=${safePromised}, slaFloorMbps=${slaFloorMbps.toFixed(1)} (${safeThreshold}%).`
  ].join(" ");

  const resp = await fetchImpl(endpointUrl, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      "x-goog-api-key": cleanKey,
      "User-Agent": "aistudio-build"
    },
    body: JSON.stringify({
      model: GEMINI_DECISIONS_MODEL,
      input: prompt
    })
  });

  if (!resp.ok) {
    return {
      ok: false,
      status: 502,
      error: `Gemini Decisions API upstream returned HTTP ${resp.status}.`
    };
  }

  const data = await resp.json();
  const rawText = extractInteractionText(data);
  if (!rawText) {
    return {
      ok: false,
      status: 502,
      error: "Gemini Decisions API returned an empty decision payload."
    };
  }

  let parsed;
  try {
    parsed = JSON.parse(rawText.trim());
  } catch {
    return {
      ok: false,
      status: 502,
      error: "Gemini Decisions API did not return valid JSON."
    };
  }

  const clampedScore = Math.max(0, Math.min(100, Math.round(Number(parsed.overallScore) || 0)));
  const rawTier = String(parsed.tierGrade ?? "").trim().toUpperCase();
  const tierGrade = ALLOWED_TIERS.has(rawTier) ? rawTier : scoreToTier(clampedScore);

  return {
    ok: true,
    evaluation: {
      recordTimestampMillis: rec.recordTimestampMillis,
      overallScore: clampedScore,
      tierGrade,
      category: redactText(String(parsed.category ?? "Network Assessment")).slice(0, 64),
      gamingReady: Boolean(parsed.gamingReady),
      videoCallReady: Boolean(parsed.videoCallReady),
      streaming4kReady: Boolean(parsed.streaming4kReady),
      slaDisputeRecommended: Boolean(parsed.slaDisputeRecommended),
      confidencePercent: Math.max(0, Math.min(100, Math.round(Number(parsed.confidencePercent ?? 90) || 90))),
      summaryReason: redactText(String(parsed.summaryReason ?? "Evaluated by Gemini Decisions API.")).slice(0, 280),
      recommendedAction: redactText(String(parsed.recommendedAction ?? "Monitor link consistency.")).slice(0, 200),
      evaluationSource: "GEMINI_DECISIONS_API",
      modelUsed: GEMINI_DECISIONS_MODEL,
      evaluatedAtMillis: nowMs
    }
  };
}

function extractInteractionText(data) {
  if (!data || typeof data !== "object") return "";
  if (typeof data.text === "string" && data.text.trim()) return data.text;
  if (Array.isArray(data.outputs)) {
    for (let i = data.outputs.length - 1; i >= 0; i -= 1) {
      const out = data.outputs[i];
      if (typeof out?.text === "string" && out.text.trim()) return out.text;
      if (Array.isArray(out?.content)) {
        const chunk = out.content.find((c) => typeof c?.text === "string" && c.text.trim());
        if (chunk) return chunk.text;
      }
    }
  }
  const candText = data?.candidates?.[0]?.content?.parts?.[0]?.text;
  return typeof candText === "string" ? candText : "";
}
