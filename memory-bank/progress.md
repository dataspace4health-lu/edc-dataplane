# memory-bank/progress.md

# Progress: edc-dataplane

## What Works

### extensions/http-pull
- ✅ Public HTTP proxy endpoint registered on EDC public web service context
- ✅ EDC bearer token authorization via `DataPlaneAuthorizationService` (enforced to also implement `EndpointDataReferenceService` at startup)
- ✅ Routing to S3 download when `DataAddress.type == "AmazonS3"` via `EndpointDataReferenceServiceRegistry`
- ✅ Routing to HTTP backend when `DataAddress.type == "HttpData"`
- ✅ Path sanitization (traversal prevention, double-slash rejection, percent-encoded dot rejection)
- ✅ SSRF prevention (scheme/host/port/path prefix validation)
- ✅ Backend auth header injection from HashiCorp Vault
- ✅ HTTP backend proxying via `java.net.http.HttpClient`
- ✅ Trailing-slash path normalization
- ✅ Unit tests: `BackendAuthResolverTest`, `HttpPullDataPlaneExtensionTest` (including startup guard test), `HttpPullProxyControllerTest` (including path normalization test)

### extensions/s3
- ✅ `S3ObjectDownloadService` fully implemented in `extensions/s3` (`s3` package, `public` class)
- ✅ Strict input validation: `bucketName`, `region`, `objectName` required; `folderName`/`objectPrefix` explicitly rejected
- ✅ Per-request credential resolution: Vault-backed `keyName` → inline DataAddress credentials → AWS SDK default chain
- ✅ Per-request `endpointOverride` from DataAddress (MinIO and custom S3-compatible endpoint support)
- ✅ Typed error responses: `404` for `NoSuchKeyException`, status pass-through for `S3Exception`, `502` for unexpected errors
- ✅ `Content-Disposition` header derived from `objectName`
- ✅ All error responses return JSON `{"error": "..."}`
- ✅ `S3DataPlaneSupportExtension`: validates `sinkChunkSizeMb > 0` at startup and logs supported DataAddress properties
- ✅ `S3ExtensionConstants`: `MONITOR_PREFIX`, `S3_SINK_CHUNK_SIZE_MB_KEY`, `DEFAULT_SINK_CHUNK_SIZE_MB` (500 MB), `SUPPORTED_DATA_ADDRESS_PROPERTIES`
- ✅ Comprehensive unit tests: `S3DataPlaneSupportExtensionTest`, `S3ObjectDownloadServiceTest` (382 lines covering all credential strategies and error paths)

### Build & Packaging
- ✅ Multi-module Gradle build with Kotlin DSL
- ✅ Shadow JAR fat JAR assembly → `build/libs/dataplane.jar`
- ✅ `extensions/s3` project dependency declared in `extensions/http-pull/build.gradle.kts`
- ✅ Dockerfile: two-stage build, non-root `appuser` (UID 10100), `eclipse-temurin:17-jre-jammy` base
- ✅ Checkstyle configuration

### Security Patches Applied
- ✅ `jackson-core` pinned to `2.21.1` (GHSA-72hv-8253-57qq — Number Length Constraint Bypass in Async Parser)
- ✅ `jackson-databind` pinned to `2.21.4` (CVE-2026-54512, CVE-2026-54513 — polymorphic type validator PTV allow-list bypasses, both HIGH)
- ✅ Jetty pinned to `12.1.7` (CVE-2026-2332 — HTTP/1.1 request smuggling via chunk extensions)
- ✅ Netty pinned to `4.1.135.Final` (CVE-2026-42583, CVE-2026-33870, CVE-2026-42584, CVE-2026-42587, CVE-2026-33871, CVE-2026-44249, CVE-2026-45416)

## What's Left to Build

| Item | Priority | Notes |
|---|---|---|
| Integration tests (S3 / MinIO) | Medium | Testcontainers + MinIO image; no end-to-end S3 test exists |
| Integration tests (HTTP proxy) | Medium | Unit tests cover logic; full EDC runtime integration test absent |
| POST/PUT support in proxy | Low | Only GET is implemented; assess downstream need |
| `extensions/common` utilities | Low | Directory exists; no content yet. Add when shared code emerges. |

## Current Status

**Production-ready.** Both extensions are fully implemented and tested. The PR 443 refactor is complete: `S3ObjectDownloadService` is in its final location (`extensions/s3`), uses per-request credentials and endpoint configuration, and is wired into the HTTP pull proxy via a direct Gradle dependency. Security patches for Jetty and Netty are applied.

## Known Issues

| # | Issue | Severity | Status |
|---|---|---|---|
| 1 | No integration tests for S3 download path | Medium | Open |
| 2 | `extensions/common` empty — intent unclear | Low | Open |
| 3 | HTTP proxy limited to GET method | Low | Open (by design) |

## Evolution of Key Decisions

| Change | Decision |
|---|---|
| Initial implementation | HTTP Pull proxy built as single JAX-RS catch-all controller in `extensions/http-pull` |
| Initial implementation | S3 support added as a separate extension to keep concerns isolated |
| Initial implementation | `java.net.http.HttpClient` chosen over Apache/OkHttp to avoid EDC stack conflicts |
| Initial implementation | Path sanitizer written without regex to avoid ReDoS |
| Initial implementation | Shadow JAR chosen for simple single-artifact Docker deployment |
| PR 443 | `S3ObjectDownloadService` moved from `extensions/http-pull` to `extensions/s3` to co-locate it with AWS SDK dependencies |
| PR 443 | Per-request `S3Client` creation adopted to support per-request credentials and `endpointOverride` — removes need for static extension-level S3 config |
| PR 443 | `S3DataPlaneSupportExtension` stripped of `@Provider` role — `S3ObjectDownloadService` is now instantiated directly by `HttpPullDataPlaneExtension` |
| PR 443 | `EndpointDataReferenceService` contract enforced at startup to prevent silent misconfiguration when EDC BOM changes |
| PR 443 | `folderName`/`objectPrefix` explicitly rejected — data plane serves individual objects only; folder-level access is out of scope |
