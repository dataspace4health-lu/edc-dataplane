# Deployment Guide: edc-dataplane

## Overview

`edc-dataplane` is distributed as a Docker image built from a two-stage Dockerfile. It runs as a single stateless container. All configuration is passed through environment variables or a mounted `config.properties` file.

---

## Prerequisites

- Docker 20.x+
- Access to a running **EDC Control Plane** (for token issuance and data plane registration)
- Access to **Hashicorp Vault** (for backend credential storage)
- For S3/MinIO data sources: access to an S3-compatible object store

---

## Building the Docker Image

```bash
# From the edc-dataplane directory
docker build -t edc-dataplane:latest .

# Tag for a container registry
docker build -t registry.example.com/ds4h/edc-dataplane:1.0.0 .
docker push registry.example.com/ds4h/edc-dataplane:1.0.0
```

The build uses a two-stage Dockerfile:
1. **Builder** (`gradle:8.8-jdk17`): runs `./gradlew shadowJar -x test` and produces `build/libs/dataplane.jar`.
2. **Runtime** (`eclipse-temurin:17-jre-jammy`): copies the JAR, installs `curl` and `jq`, creates a non-root user (`appuser`, UID `10100`), and runs the JAR.

---

## Running with Docker

### Minimal example

```bash
docker run --rm \
  -p 8185:8185 \
  -e edc.dataplane.proxy.public.endpoint=https://dataplane.example.com \
  -e web.http.public.port=8185 \
  -e web.http.public.path=/api/public \
  -e edc.vault.hashicorp.url=https://vault.example.com \
  -e edc.vault.hashicorp.token=hvs.XXXXXXXX \
  edc-dataplane:latest
```

### With a config file

Mount a `config.properties` file instead of individual environment variables:

```bash
docker run --rm \
  -p 8185:8185 \
  -v /path/to/config.properties:/app/config.properties \
  -e EDC_FS_CONFIG=/app/config.properties \
  edc-dataplane:latest
```

`config.properties` example:

```properties
edc.dataplane.proxy.public.endpoint=https://dataplane.example.com
web.http.public.port=8185
web.http.public.path=/api/public
edc.vault.hashicorp.url=https://vault.example.com
edc.vault.hashicorp.token=hvs.XXXXXXXX
edc.dataplane.aws.sink.chunk.size.mb=500
```

---

## Environment Variables Reference

### Required

| Variable | Description |
|---|---|
| `edc.dataplane.proxy.public.endpoint` | Publicly reachable base URL of this data plane (no trailing slash). Reported to the control plane for consumer token generation. |

### Public API

| Variable | Default | Description |
|---|---|---|
| `web.http.public.port` | `8185` | Port the public API listens on |
| `web.http.public.path` | `/api/public` | Path prefix for the public API |

### Hashicorp Vault

| Variable | Description |
|---|---|
| `edc.vault.hashicorp.url` | Vault server URL (e.g. `https://vault.example.com`) |
| `edc.vault.hashicorp.token` | Vault access token |
| `edc.vault.hashicorp.timeout.seconds` | *(optional)* HTTP timeout for Vault requests |

### S3 Extension

| Variable | Default | Description |
|---|---|---|
| `edc.dataplane.aws.sink.chunk.size.mb` | `500` | S3 multipart sink chunk size in MB. Must be > 0. |

### Logging

| Variable | Default | Description |
|---|---|---|
| `LOG_LEVEL` | `info` | JVM log level passed to the startup command |

### EDC Control Plane Integration

| Variable | Description |
|---|---|
| `edc.controlplane.api.auth.header` | Auth header name for control plane callback |
| `edc.controlplane.api.auth.value` | Auth header value for control plane callback |
| `edc.dpf.selector.url` | Data plane selector URL on the control plane |
| `web.http.control.port` | Port for the control API (default: `8184`) |
| `web.http.control.path` | Path for the control API (default: `/api/control`) |

---

## Ports

| Port | Purpose |
|---|---|
| `8185` | Public API — data consumer requests |
| `8184` | Control API — data plane signaling from control plane |

> Ensure only port `8185` is exposed publicly. Port `8184` should be accessible only from the control plane (internal network).

---

## Health Check

The EDC runtime exposes an observability endpoint at `/api/check/health` (via `edc.api.observability`):

```bash
curl http://localhost:8185/api/check/health
```

Docker health check example:

```dockerfile
HEALTHCHECK --interval=30s --timeout=10s --start-period=30s --retries=3 \
  CMD curl -f http://localhost:8185/api/check/health || exit 1
```

---

## Docker Compose Example

```yaml
version: "3.9"
services:
  edc-dataplane:
    image: edc-dataplane:latest
    ports:
      - "8185:8185"
    environment:
      edc.dataplane.proxy.public.endpoint: "https://dataplane.example.com"
      web.http.public.port: "8185"
      web.http.public.path: "/api/public"
      web.http.control.port: "8184"
      web.http.control.path: "/api/control"
      edc.vault.hashicorp.url: "https://vault.example.com"
      edc.vault.hashicorp.token: "${VAULT_TOKEN}"
      edc.dataplane.aws.sink.chunk.size.mb: "500"
    healthcheck:
      test: ["CMD", "curl", "-f", "http://localhost:8185/api/check/health"]
      interval: 30s
      timeout: 10s
      retries: 3
      start_period: 30s
    restart: unless-stopped
```

---

## Kubernetes Deployment

For Kubernetes and Helm-based deployments, see [`INFRASTRUCTURE.md`](INFRASTRUCTURE.md).

---

## Rollback

1. Identify the previously stable image tag (e.g. from the container registry).
2. Update the deployment to point to the previous image:
   ```bash
   kubectl set image deployment/edc-dataplane edc-dataplane=registry.example.com/ds4h/edc-dataplane:<previous-tag>
   ```
3. Verify the rollout:
   ```bash
   kubectl rollout status deployment/edc-dataplane
   ```
4. If using Helm:
   ```bash
   helm rollback edc-dataplane <revision>
   ```

---

## Security Considerations

- The container runs as UID `10100` (non-root) — do not override with `--user root`.
- Never log or expose the Vault token. Pass it via a Kubernetes Secret or Docker secret, not as a plain environment variable in `docker-compose.yml`.
- Restrict network access to port `8184` (control API) to the control plane only.
- The `Authorization` header (EDC bearer token) is never logged by the data plane.
