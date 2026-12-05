import { redactText } from "./security.mjs";

const SENSITIVE_KEY_RE = /(authorization|token|secret|password|keybase64|signature|privatekey)/i;

function sanitizeValue(key, value) {
  if (SENSITIVE_KEY_RE.test(String(key))) {
    return "[REDACTED]";
  }
  if (value === null || value === undefined) {
    return value;
  }
  if (typeof value === "string") {
    return redactText(value);
  }
  if (typeof value === "number" || typeof value === "boolean") {
    return value;
  }
  if (Array.isArray(value)) {
    return value.slice(0, 20).map((item) => sanitizeValue("item", item));
  }
  if (typeof value === "object") {
    const out = {};
    for (const [k, v] of Object.entries(value)) {
      out[k] = sanitizeValue(k, v);
    }
    return out;
  }
  return String(value).slice(0, 120);
}

/**
 * Structured Cloud Logging JSON logger that strips sensitive keys and scrubs PII.
 */
export function createStructuredLogger({
  service = "pulsenet-control-plane",
  sink = (line) => process.stdout.write(`${line}\n`),
  silent = false
} = {}) {
  function emit(severity, event, fields = {}) {
    if (silent) return;
    const sanitized = {};
    for (const [k, v] of Object.entries(fields)) {
      sanitized[k] = sanitizeValue(k, v);
    }
    const entry = {
      severity,
      timestamp: new Date().toISOString(),
      service,
      event,
      ...sanitized
    };
    sink(JSON.stringify(entry));
  }

  return {
    info: (event, fields) => emit("INFO", event, fields),
    warn: (event, fields) => emit("WARNING", event, fields),
    error: (event, fields) => emit("ERROR", event, fields)
  };
}
