# Architecture: edc-dataplane

## Overview

`edc-dataplane` is a custom Eclipse Dataspace Connector (EDC) Data Plane for the Dataspace4Health (DS4H) project. It runs as a single deployable fat JAR and exposes one public HTTP endpoint through which data consumers pull data using EDC-issued bearer tokens.

The runtime is composed of EDC core services (from EDC BOMs) plus two custom `ServiceExtension` implementations.

---

## System Context

```
┌────────────────────────────────────────────────────────────────────┐
│  Data Consumer                                                     │
│  GET /api/public/<path>                                            │
│  Authorization: Bearer <edc-token>                                 │
└───────────────────────────┬────────────────────────────────────────┘
                            │ HTTPS
                            ▼
┌────────────────────────────────────────────────────────────────────┐
│  edc-dataplane  (this service)                                     │
│                                                                    │
│  ┌─────────────────────────────────────────────────────────────┐  │
│  │  HttpPullProxyController  (public API context, port 8185)   │  │
│  └──────────────────────┬──────────────────────────────────────┘  │
│                         │                                          │
│           ┌─────────────┴──────────────┐                          │
│           │                            │                          │
│    type==HttpData               type==AmazonS3                    │
│           │                            │                          │
│           ▼                            ▼                          │
│  ┌─────────────────┐       ┌──────────────────────────┐          │
│  │  Backend HTTP   │       │  S3ObjectDownloadService  │          │
│  │  Service        │       │  (extensions/s3)          │          │
│  │  (proxied GET)  │       │                           │          │
│  └─────────────────┘       └──────────┬───────────────┘          │
│                                        │                          │
│                                        ▼                          │
│                             ┌─────────────────────┐              │
│                             │  S3 / MinIO bucket   │              │
│                             └─────────────────────┘              │
└────────────────────────────────────────────────────────────────────┘
                            │
              ┌─────────────┴────────────┐
              │                          │
              ▼                          ▼
   ┌──────────────────┐      ┌────────────────────┐
   │  Hashicorp Vault │      │  EDC Control Plane  │
   │  (secrets)       │      │  (token issuance,   │
   └──────────────────┘      │   contract mgmt)    │
                             └────────────────────┘
```

---

## Component Diagram

```
┌─────────────────────────────────────────────────────────┐
│                  EDC Runtime (Fat JAR)                   │
│                                                         │
│  ┌──────────────────────────────────────────────────┐   │
│  │           extensions/http-pull                   │   │
│  │                                                  │   │
│  │  HttpPullDataPlaneExtension (ServiceExtension)   │   │
│  │    ├── registers HttpPullProxyController         │   │
│  │    │     (JAX-RS @Path("{any:.*}"), GET only)    │   │
│  │    ├── registers BackendAuthResolver             │   │
│  │    ├── registers S3 type in                      │   │
│  │    │     EndpointDataReferenceServiceRegistry    │   │
│  │    └── instantiates S3ObjectDownloadService      │   │
│  │                                                  │   │
│  │  HttpPullProxyController                         │   │
│  │    ├── DataPlaneAuthorizationService (EDC)       │   │
│  │    ├── BackendAuthResolver                       │   │
│  │    ├── java.net.http.HttpClient                  │   │
│  │    └── S3ObjectDownloadService                   │   │
│  │                                                  │   │
│  │  BackendAuthResolver                             │   │
│  │    └── Vault (EDC SPI)                           │   │
│  └──────────────────────────────────────────────────┘   │
│                                                         │
│  ┌──────────────────────────────────────────────────┐   │
│  │           extensions/s3                          │   │
│  │                                                  │   │
│  │  S3DataPlaneSupportExtension (ServiceExtension)  │   │
│  │    └── validates sinkChunkSizeMb > 0             │   │
│  │         (configuration validation only)          │   │
│  │                                                  │   │
│  │  S3ObjectDownloadService (public)                │   │
│  │    ├── AwsClientProvider (EDC/AWS SDK v2)        │   │
│  │    ├── Vault (EDC SPI) — for keyName lookup      │   │
│  │    └── Monitor (EDC SPI)                         │   │
│  └──────────────────────────────────────────────────┘   │
│                                                         │
│  EDC Core Services (from BOM):                          │
│    DataPlaneAuthorizationService                        │
│    EndpointDataReferenceServiceRegistry                 │
│    PublicEndpointGeneratorService                       │
│    PortMappingRegistry, Vault, Monitor, WebService      │
│    DataPlane Signaling + Selector APIs                  │
└─────────────────────────────────────────────────────────┘
```

---

## Request Flow

### HTTP Data Pull

```
Consumer
  → GET /api/public/some/path
    Authorization: Bearer <token>
  → HttpPullProxyController.proxyGet()
    → authorizationService.authorize(token)         # validate EDC token
    → sanitizePath(requestPath)                     # strip slashes, reject traversal
    → buildCombinedPath(dataAddressPath, reqPath)   # merge data address path + request path
    → isValidTargetUrl(baseUrl, targetUrl)          # SSRF check
    → BackendAuthResolver.resolve(dataAddress)      # inject Vault/inline credential
    → HttpClient.send(proxiedRequest)
  → stream backend response to consumer
```

### S3 / MinIO Pull

```
Consumer
  → GET /api/public/
    Authorization: Bearer <token>
  → HttpPullProxyController.proxyGet()
    → authorizationService.authorize(token)         # validate EDC token
    → DataAddress.type == "AmazonS3"
    → sanitizedPath must be empty (no sub-key nav)
    → S3ObjectDownloadService.download(dataAddress)
      → validateSingleObjectDownload()              # bucketName, region, objectName required
      → createS3ClientRequest()                     # resolve credentials (keyName → Vault,
      →                                             #   or accessKeyId/secretAccessKey inline)
      → AwsClientProvider.s3Client(request)
      → s3Client.getObject(bucket, key)
    → stream S3 object to consumer
```

---

## Key Design Patterns

### 1. EDC ServiceExtension Pattern
Both modules implement `org.eclipse.edc.spi.system.ServiceExtension`. Registration is via Java SPI (`META-INF/services/org.eclipse.edc.spi.system.ServiceExtension`). Extensions use `@Inject` for EDC-managed dependencies and `@Configuration`/`@Settings` for typed config.

### 2. Catch-All JAX-RS Proxy
`HttpPullProxyController` is annotated `@Path("{any:.*}")` — it catches all GET requests on the public web service context and routes internally based on `DataAddress.type`. This allows a single endpoint to serve multiple data types.

### 3. Data-Type Routing
The `type` field of the resolved `DataAddress` acts as a discriminator:
- `"AmazonS3"` → `S3ObjectDownloadService`
- anything else → HTTP proxy via `java.net.http.HttpClient`

### 4. Backend Auth Resolution (HTTP type)
`BackendAuthResolver` supports three modes in priority order:
1. **authCode** — token value stored directly in the DataAddress (highest priority).
2. **secretName** — Vault key resolved at runtime.
3. **No auth** — `authKey` absent; no header injected.

### 5. S3 Credential Resolution (S3 type)
`S3ObjectDownloadService.createS3ClientRequest()` supports three modes in priority order:
1. **keyName** (Vault) — JSON payload containing either `AwsTemporarySecretToken` (with `sessionToken`) or `AwsSecretToken`.
2. **accessKeyId + secretAccessKey** inline in DataAddress.
3. **Default credentials** (AWS SDK default chain — for IAM role / env var based auth).

### 6. Security: Defense in Depth
Three layers in `HttpPullProxyController`:
1. **Token authorization** — EDC bearer token validated against the control plane.
2. **Path sanitization** — `sanitizePath()` rejects `..`, `%2e`/`%2E`, and `//` without regex (avoids ReDoS).
3. **SSRF prevention** — `isValidTargetUrl()` normalizes base and target URIs and asserts matching scheme, host, port, and path prefix.

### 7. Cross-Extension Dependency
`S3ObjectDownloadService` lives in `extensions/s3` but is consumed by `extensions/http-pull`. Rather than EDC service injection (which would require `@Provider`/`@Inject` and add lifecycle complexity), `HttpPullDataPlaneExtension` instantiates it directly. `extensions/http-pull` declares a Gradle project dependency on `extensions/s3`.

### 8. Fat JAR + Two-Stage Docker Build
The Shadow plugin produces a single `dataplane.jar`. The Dockerfile uses a two-stage build: `gradle:8.8-jdk17` builder → `eclipse-temurin:17-jre-jammy` runtime. The runtime image runs as UID `10100` (non-root).

---

## Module Dependency Graph

```
Root build (dataplane.jar)
  ├── extensions/http-pull
  │     └── extensions/s3          (project dependency)
  └── extensions/s3
        ├── edc.aws.s3.core
        ├── edc.data.plane.aws.s3
        ├── edc.transfer.spi
        ├── edc.vault.hashicorp
        ├── edc.web.spi
        └── edc.api.observability
```

---

## Technology Stack

| Layer | Technology | Version |
|---|---|---|
| Dataspace Protocol | Eclipse Dataspace Connector (EDC) | 0.15.1 |
| Runtime | Java | 17 (source/target) |
| Build | Gradle (Kotlin DSL) | 8.x |
| Object Storage | AWS SDK v2 (S3) | via EDC BOM |
| Secret Management | Hashicorp Vault | via EDC BOM |
| Container | eclipse-temurin:17-jre-jammy | — |
| Web Framework | Jakarta RS / Jetty | via EDC BOM |

---

## Security Hardening (Dependency Pins)

The root `build.gradle.kts` forces specific versions to mitigate known CVEs:

| Library | Pinned Version | CVE / Advisory |
|---|---|---|
| `jackson-core` | `2.21.1` | GHSA-72hv-8253-57qq — Number Length Constraint Bypass |
| Jetty (`org.eclipse.jetty.*`) | `12.1.7` | CVE-2026-2332 — HTTP/1.1 request smuggling |
| Netty (`io.netty`) | `4.1.133.Final` | CVE-2026-42583, CVE-2026-33870, CVE-2026-42584, CVE-2026-42587, CVE-2026-33871 |

---

## Scope Boundaries

This repository is **data plane only**:
- ❌ No contract negotiation or policy evaluation (control plane responsibility).
- ❌ No catalog or asset management (control plane responsibility).
- ❌ No POST/PUT data transfer (GET only — data consumers pull, not push).
- ❌ No S3 key prefix browsing (single-object downloads only).
