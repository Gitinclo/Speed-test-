# Pin base image to Node 20 Alpine LTS (update digest via Dependabot/Renovate before prod promotion)
FROM node:20.19.0-alpine3.21 AS runtime

LABEL org.opencontainers.image.title="pulsenet-control-plane" \
      org.opencontainers.image.description="PulseNet Google Cloud Run control plane (asia-south1)" \
      org.opencontainers.image.licenses="MIT"

WORKDIR /app

# Create unprivileged system user and lock file permissions
RUN addgroup -S pulsenet && adduser -S -D -H -G pulsenet pulsenet

COPY --chown=pulsenet:pulsenet package.json server.mjs ./
COPY --chown=pulsenet:pulsenet lib ./lib

ENV NODE_ENV=production \
    PORT=8080 \
    GCP_REGION=asia-south1 \
    PULSENET_REQUIRE_REGISTERED_KEYS=true \
    PULSENET_REQUIRE_PAYLOAD_ENCRYPTION=false \
    PULSENET_REQUIRE_PAYLOAD_ENCRYPTION=false

USER pulsenet
EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=5s --start-period=10s --retries=3 \
  CMD node -e "fetch('http://127.0.0.1:' + (process.env.PORT || 8080) + '/healthz').then(r => process.exit(r.ok ? 0 : 1)).catch(() => process.exit(1))"

CMD ["node", "server.mjs"]
