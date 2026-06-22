# memory-bank/progress.md

# Progress: edc-dataplane

## What Works

### extensions/http-pull
- ✅ Public HTTP proxy endpoint registered on EDC public web service context
- ✅ EDC bearer token authorization via `DataPlaneAuthorizationService`
- ✅ Path sanitization (traversal prevention, double-slash rejection, percent-encoded dot rejection)
- ✅ SSRF prevention (scheme/host/port/path prefix validation)
- ✅ Backend auth header injection from Hashicorp Vault
- ✅ HTTP backend proxying via `java.net.http.HttpClient`
- ✅ Routing to S3 download when `DataAddress.type == "AmazonS3"`
- ✅ Unit tests: `BackendAuthResolverTest`, `HttpPullDataPlaneExtensionTest`, `HttpPullProxyControllerTest`

### extensions/s3
- ✅ `S3Client` configured and registered as EDC service at startup
- ✅ S3/MinIO object download with correct `Content-Type` from S3 metadata
- ✅ Custom endpoint support (MinIO compatibility)
- ✅ Static credential provider
- ✅ Unit tests: `S3DataPlaneSupportExtensionTest`, `S3ObjectDownloadServiceTest`

### Build & Packaging
- ✅ Multi-module Gradle build with Kotlin DSL
- ✅ Shadow JAR fat JAR assembly
- ✅ Dockerfile for containerized deployment
- ✅ Checkstyle configuration

## What's Left to Build

| Item | Priority | Notes |
|---|---|---|
| `extensions/common` utilities | Low | Directory exists; no content yet. Add when shared code emerges. |
| Integration tests (S3 / MinIO) | Medium | Testcontainers + MinIO image; no end-to-end S3 test exists |
| Integration tests (HTTP proxy) | Medium | MockWebServer tests exist in unit tests; full EDC runtime integration test absent |
| POST/PUT support in proxy | Low | Only GET is implemented; assess downstream need |
| S3 prefix/sub-key navigation | Low | Single-object only; extend if consumers need key prefix browsing |

## Current Status

**Stable baseline.** Both extensions are fully implemented and unit-tested. The project builds and packages successfully. No open feature work is in progress.

The Memory Bank was initialized at commit `baba75542326ff92a6bed17f7cc08bb2ad2d78f4`.

## Known Issues

| # | Issue | Severity | Status |
|---|---|---|---|
| 1 | No integration tests for S3 download path | Medium | Open |
| 2 | `extensions/common` empty — intent unclear | Low | Open |
| 3 | HTTP proxy limited to GET method | Low | Open (by design) |
| 4 | Dockerfile content not verified against documented pattern | Low | Open |

## Evolution of Key Decisions

| Version / Commit | Decision |
|---|---|
| Initial implementation | HTTP Pull proxy built as single JAX-RS catch-all controller |
| Initial implementation | S3 support added as a separate extension to keep concerns isolated |
| Initial implementation | `java.net.http.HttpClient` chosen over Apache/OkHttp to avoid EDC stack conflicts |
| Initial implementation | Path sanitizer written without regex to avoid ReDoS |
| Initial implementation | Shadow JAR chosen for simple single-artifact Docker deployment |
