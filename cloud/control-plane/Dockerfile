FROM node:20-alpine AS runtime
WORKDIR /app

# Run as non-root user for Cloud Run hardening
RUN addgroup -S pulsenet && adduser -S pulsenet -G pulsenet

COPY package.json server.mjs ./
COPY lib ./lib

ENV NODE_ENV=production \
    PORT=8080 \
    GCP_REGION=asia-south1

USER pulsenet
EXPOSE 8080

CMD ["node", "server.mjs"]
