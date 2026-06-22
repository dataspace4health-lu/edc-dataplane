# Security Policy: edc-dataplane

## Overview

This document describes the security controls implemented in `edc-dataplane`, known CVE mitigations, and the process for reporting vulnerabilities.

---

## Implemented Security Controls

### 1. Bearer Token Authorization

Every request to the public endpoint (`/api/public/*`) is validated against the EDC `DataPlaneAuthorizationService` before any backend access is attempted. Invalid or expired tokens receive a `403 Forbidden` response. Missing tokens receive `401 Unauthorized`.

The token is never forwarded to backend services.

### 2. Path Traversal Prevention

The `sanitizePath()` method in `HttpPullProxyController` rejects any request path containing:
- `..` — directory traversal
- `%2e` / `%2E` — percent-encoded dot (traversal bypass)
- `//` — double-slash sequences

This is implemented **without regular expressions** to avoid ReDoS (Regular Expression Denial of Service) vulnerabilities.

### 3. SSRF Prevention (Server-Side Request Forgery)

The `isValidTargetUrl()` method validates that the constructed backend URL matches the authorized `baseUrl` from the `DataAddress` on all four dimensions:
- **Scheme** — must match (e.g. `https` → `https`)
- **Host** — must match exactly
- **Port** — must match exactly
- **Path prefix** — target path must start with the base path

This prevents an attacker from crafting a request path that redirects the proxy to an unintended internal service.

### 4. Credential Isolation

Backend credentials (API keys, bearer tokens) are stored in **Hashicorp Vault** and injected transparently at request time. They are never:
- Included in responses to consumers
- Logged (even at DEBUG level — only the header _name_ is logged, never the value)
- Stored in the data plane's own state

### 5. S3 Sub-Key Navigation Rejection

S3 pull requests with a non-empty path suffix are rejected with `400 Bad Request`. This prevents consumers from navigating beyond the single authorized object.

### 6. Non-Root Container

The Docker runtime image runs as UID `10100` (non-root user `appuser`) to limit the blast radius of container escape vulnerabilities.

### 7. Dependency Version Pinning

The root `build.gradle.kts` enforces specific library versions to mitigate known CVEs that EDC BOM 0.15.1 does not resolve:

| Library | Forced Version | CVE / Advisory | Severity |
|---|---|---|---|
| `jackson-core` | `2.21.1` | GHSA-72hv-8253-57qq — Number Length Constraint Bypass in Async Parser | Medium |
| Jetty (`org.eclipse.jetty.*`) | `12.1.7` | CVE-2026-2332 — HTTP/1.1 request smuggling via malformed chunk extensions | High |
| Netty (`io.netty`) | `4.1.133.Final` | CVE-2026-42583, CVE-2026-33870, CVE-2026-42584, CVE-2026-42587, CVE-2026-33871 | High |

> **Note:** Only `jackson-core` was patched to `2.21.1`. `jackson-annotations` and `jackson-databind` have no `2.21.1` release and remain at BOM-resolved versions.

### 8. Docker Base Image

The runtime stage uses `eclipse-temurin:17-jre-jammy` with the `jammy` (Ubuntu 22.04) distro variant pinned explicitly. This prevents inheriting newer Ubuntu bases that include vulnerable `/usr/bin/pebble`.

---

## Security Best Practices for Operators

### Vault Token Management

- Use short-lived Vault tokens with minimal required policies (read-only on the paths used by `secretName` keys).
- Rotate Vault tokens regularly.
- Pass the Vault token as a Kubernetes Secret or Docker secret — never hardcode it in `docker-compose.yml` or Helm `values.yaml`.

### Network Isolation

- Port `8185` (public API): expose to the internet or the consumer-facing network only.
- Port `8184` (control API): restrict to the control plane network segment only. This port must never be publicly accessible.

### TLS

- Always deploy behind a TLS-terminating reverse proxy (e.g. Nginx, Traefik, Ingress controller) or use EDC's built-in TLS if configured.
- Ensure `edc.dataplane.proxy.public.endpoint` uses `https://`.

### DataAddress Credentials

- **Preferred**: Use `keyName` (Vault-backed) for S3 credentials and `secretName` (Vault-backed) for HTTP credentials.
- **Avoid**: Inline `accessKeyId`/`secretAccessKey` or `authCode` in the DataAddress. These are stored in the control plane database.

### S3 Credentials

- Use temporary STS credentials (with `sessionToken`) over long-lived static credentials wherever possible.
- Scope S3 IAM policies to the minimum required: `s3:GetObject` on the specific bucket/key prefix.

### Container Hardening

- Do not run the container with `--privileged` or `--user root`.
- Use read-only root filesystem: `--read-only` (the application writes no files to disk at runtime).
- Apply seccomp and AppArmor profiles in production Kubernetes deployments.

---

## Vulnerability Reporting

If you discover a security vulnerability in this project:

1. **Do not open a public GitHub/Azure DevOps issue.**
2. Contact the DS4H security team directly at the project's internal security channel.
3. Provide a clear description of the vulnerability, reproduction steps, and potential impact.
4. Allow reasonable time for triage and patching before any public disclosure.

---

## Dependency Scanning

This project should be scanned regularly with:

- **Trivy** — container image scanning (CVE detection in OS packages and JAR dependencies)
- **OWASP Dependency Check** — Java dependency CVE scanning
- **Azure DevOps Dependabot** or equivalent — automated dependency update PRs

Trivy security scan fixes are tracked in the commit history (search for `trivy` in git log).

---

## Security-Relevant Commits

| Commit | Description |
|---|---|
| `a181e2f` | Security fix: upgraded `jackson-core` to `2.21.1` (GHSA-72hv-8253-57qq) |
| `dc9c2c5` | Security: pinned Jetty to `12.1.7` (CVE-2026-2332) and Netty to `4.1.133.Final` (multiple CVEs) |
| `28d1717` | Dockerfile hardened: non-root user, pinned base image variant |
