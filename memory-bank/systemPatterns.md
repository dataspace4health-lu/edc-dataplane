# memory-bank/systemPatterns.md

# System Patterns: edc-dataplane

## Architecture Overview

```
┌─────────────────────────────────────────────────────┐
│                  EDC Runtime (Fat JAR)               │
│                                                     │
│  ┌──────────────────────────────────────────────┐   │
│  │         extensions/http-pull                 │   │
│  │                                              │   │
│  │  HttpPullDataPlaneExtension (ServiceExtension│   │
│  │    ├── registers HttpPullProxyController      │   │
│  │    │     (JAX-RS, @Path("{any:.*}"), GET only)│   │
│  │    └── registers BackendAuthResolver          │   │
│  │                                              │   │
│  │  HttpPullProxyController                     │   │
│  │    ├── DataPlaneAuthorizationService (EDC)   │   │
│  │    ├── BackendAuthResolver                   │   │
│  │    ├── java.net.http.HttpClient              │   │
│  │    └── S3ObjectDownloadService               │   │
│  │                                              │   │
│  │  BackendAuthResolver                         │   │
│  │    └── Vault (EDC SPI)                       │   │
│  └──────────────────────────────────────────────┘   │
│                                                     │
│  ┌──────────────────────────────────────────────┐   │
│  │         extensions/s3                        │   │
│  │                                              │   │
│  │  S3DataPlaneSupportExtension (ServiceExtension│  │
│  │    └── registers S3ObjectDownloadService     │   │
│  │          (as EDC service)                    │   │
│  │                                              │   │
│  │  S3ObjectDownloadService                     │   │
│  │    └── S3Client (AWS SDK v2)                 │   │
│  └──────────────────────────────────────────────┘   │
│                                                     │
│  EDC Core Services (from BOM):                      │
│    DataPlaneAuthorizationService                    │
│    Vault, Monitor, WebService                       │
│    DataPlane Signaling + Selector APIs              │
└─────────────────────────────────────────────────────┘
```

## Key Design Patterns

### 1. EDC ServiceExtension Pattern
Both modules implement `org.eclipse.edc.spi.system.ServiceExtension`. Registration is via Java SPI (`META-INF/services/org.eclipse.edc.spi.system.ServiceExtension`). Extensions use `@Inject` for EDC-managed dependencies and `@Provider` to expose new services to the EDC context.

```java
// Registration of a new service (S3DataPlaneSupportExtension)
@Provider
public S3ObjectDownloadService s3ObjectDownloadService() { ... }

// Consumption of EDC services (HttpPullDataPlaneExtension)
@Inject
private DataPlaneAuthorizationService authorizationService;
```

### 2. Proxy Controller Pattern (JAX-RS)
`HttpPullProxyController` is a catch-all JAX-RS resource (`@Path("{any:.*}")`) registered on EDC's public web service context. It accepts all GET requests and routes internally based on the `DataAddress.type` from the authorized token.

### 3. Data Type Routing
Inside the proxy controller, routing is determined by the `type` field of the resolved `DataAddress`:
- `"AmazonS3"` → delegate to `S3ObjectDownloadService`
- anything else (treated as HTTP) → proxy via `java.net.http.HttpClient`

The constant `HttpPullExtensionConstants.S3_DATA_TYPE = "AmazonS3"` is the discriminator.

### 4. Backend Auth Resolution
`BackendAuthResolver` reads a `secretName` property from the `DataAddress`, looks it up in the EDC `Vault`, and returns a typed `AuthHeader` record. The secret value in Vault must be JSON: `{"name":"<header-name>","value":"<header-value>"}`. If `secretName` is absent, no auth header is injected.

### 5. Security: Defense in Depth
Three layers of protection in `HttpPullProxyController.proxyGet()`:
1. **Token authorization** — `DataPlaneAuthorizationService.authorize()` validates the EDC bearer token and returns the authorized `DataAddress`.
2. **Path sanitization** — `sanitizePath()` strips leading slashes, rejects `..`, `%2e`/`%2E`, and `//` sequences (no-regex implementation to avoid ReDoS).
3. **SSRF prevention** — `isValidTargetUrl()` normalizes base and target URIs and asserts matching scheme, host, port, and path prefix.

### 6. S3 Client Configuration
`S3DataPlaneSupportExtension` builds an `S3Client` from EDC config properties:
- `s3.endpoint` — custom endpoint URL (for MinIO)
- `s3.region` — AWS region
- `s3.access.key.id` / `s3.secret.access.key` — static credentials

`S3ObjectDownloadService` reads `bucketName` and `keyName` from the `DataAddress` properties and streams the object using `ResponseInputStream<GetObjectResponse>` directly into a JAX-RS `Response` with correct `Content-Type` from S3 metadata.

### 7. Build: Shadow JAR + Docker
The root `build.gradle.kts` applies the Shadow plugin to produce a single fat JAR (`edc-dataplane.jar`). The `Dockerfile` uses a two-step pattern: `gradle shadowJar` in a builder stage, then copies the JAR into a `eclipse-temurin:21-jre` image with a non-root user (`edcuser`).

## Component Relationships

```
HttpPullDataPlaneExtension
  creates → HttpPullProxyController
              uses → DataPlaneAuthorizationService (EDC)
              uses → BackendAuthResolver
                       uses → Vault (EDC)
              uses → HttpClient (java.net.http)
              uses → S3ObjectDownloadService
                       uses → S3Client (AWS SDK v2)
                                configured by S3DataPlaneSupportExtension
```

## Critical Implementation Notes

- `HttpPullProxyController` injects `S3ObjectDownloadService` — this creates a **cross-extension dependency**. `S3DataPlaneSupportExtension` must be loaded before `HttpPullDataPlaneExtension`. EDC resolves this automatically via `@Inject` since both are registered via SPI.
- The proxy uses `java.net.http.HttpClient` (not Apache HTTP or OkHttp) to avoid adding a dependency that would conflict with EDC's own HTTP stack.
- S3 paths that include additional request path segments are **rejected** (no sub-key navigation); only single-object downloads are supported.
