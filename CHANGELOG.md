# Changelog: edc-dataplane

All notable changes to this project are documented here. Dates are approximate based on commit history.

---

## [Unreleased]

### Security
- Pinned `com.fasterxml.jackson.core:jackson-databind` to `2.21.4` — fixes CVE-2026-54512 (HIGH): `PolymorphicTypeValidator` allow-list bypassed via generic type parameters in the type ID (e.g. `ArrayList<EvilClass>` passes PTV check for `ArrayList`; nested type arguments are never validated). Affects 2.10.0–2.21.3; fixed in 2.18.8, **2.21.4**, 3.1.4.
- Pinned `com.fasterxml.jackson.core:jackson-databind` to `2.21.4` — fixes CVE-2026-54513 (HIGH): `BasicPolymorphicTypeValidator.Builder.allowIfSubTypeIsArray()` allowlists any array type based solely on `clazz.isArray()` without validating the component type, allowing `EvilType[]` to bypass an explicit allow-list. Affects 2.10.0–2.21.3; fixed in 2.18.8, **2.21.4**, 3.1.4.

---

## [task-1130] — Memory Bank & Documentation

### Added
- Axet rules (`.axetrules/`) and Memory Bank (`memory-bank/`) for AI-assisted development context.
- Comprehensive project documentation: `README.md`, `ARCHITECTURE.md`, `API.md`, `DEPLOYMENT.md`, `SECURITY.md`, `CONTRIBUTING.md`, `CHANGELOG.md`, `TROUBLESHOOTING.md`, `INFRASTRUCTURE.md`, `LICENSE`.

---

## [PR 443] — AWS S3 Data Transfer Changes (`dc9c2c5`)

### Changed
- **`S3ObjectDownloadService` relocated** from `extensions/http-pull` (`httppull` package) to `extensions/s3` (`s3` package). Class is now `public`.
- **`S3ObjectDownloadService` comprehensively rewritten**:
  - Strict input validation: `bucketName`, `region`, and `objectName` are required; `folderName`/`objectPrefix` are explicitly rejected.
  - Per-request credential support: `keyName` (Vault-backed), `accessKeyId`/`secretAccessKey` inline in DataAddress, or AWS SDK default chain.
  - Per-request `endpointOverride` support in DataAddress (replaces static extension-level S3 endpoint config).
  - Typed error responses: `404` for `NoSuchKeyException`, status pass-through for `S3Exception`, `502` for unexpected errors.
  - `Content-Disposition` header derived from `objectName` path.
  - All error responses are JSON `{"error": "..."}`.
- **`S3DataPlaneSupportExtension`** simplified: no longer creates an `S3Client` or acts as `@Provider`. Now validates `sinkChunkSizeMb > 0` and logs supported DataAddress properties at startup.
- **`HttpPullDataPlaneExtension`** updated:
  - Instantiates `S3ObjectDownloadService` directly (cross-extension via Gradle project dependency).
  - Registers S3 type with `EndpointDataReferenceServiceRegistry`.
  - Enforces that injected `DataPlaneAuthorizationService` implements `EndpointDataReferenceService`; throws `IllegalStateException` at startup if not.
- **`S3ExtensionConstants`** expanded: added `MONITOR_PREFIX`, `S3_SINK_CHUNK_SIZE_MB_KEY`, `DEFAULT_SINK_CHUNK_SIZE_MB` (500 MB), `SUPPORTED_DATA_ADDRESS_PROPERTIES`.
- **`HttpPullExtensionConstants`**: added `HTTP_DATA_TYPE = "HttpData"` constant.

### Added
- `extensions/s3/build.gradle.kts` now includes full dependency set: `edc.aws.s3.core`, `edc.data.plane.aws.s3`, `edc.transfer.spi`, `edc.vault.hashicorp`, `edc.web.spi`, `edc.api.observability`, `jersey.common` (test runtime).
- `extensions/http-pull/build.gradle.kts`: added `project(":extensions:s3")` inter-module dependency.
- New unit test `HttpPullDataPlaneExtensionTest.testInitializeWithNonEndpointDataReferenceServiceThrowsException`.
- New unit test `HttpPullProxyControllerTest.proxyGet_withDataAddressPathWithTrailingSlash_shouldNormalizePath`.
- New comprehensive `S3ObjectDownloadServiceTest` in `extensions/s3` (382 lines).

### Removed
- Old `S3ObjectDownloadServiceTest` from `extensions/http-pull` (was 125 lines, replaced by comprehensive version in `extensions/s3`).

### Security
- Pinned Jetty (`org.eclipse.jetty.*`) to `12.1.7` — fixes CVE-2026-2332 (HTTP/1.1 request smuggling, HIGH).
- Pinned Netty (`io.netty`) to `4.1.133.Final` — fixes CVE-2026-42583, CVE-2026-33870, CVE-2026-42584, CVE-2026-42587, CVE-2026-33871.

---

## [PR 433] — Non-Alphanumeric User Support (`8a5f9dd`)

### Changed
- Added support for non-alphanumeric characters in user-related fields.

---

## [PR 428] — Download ZIP URL Fix (`5e17626`)

### Fixed
- Corrected the URL used for ZIP file downloads.

---

## [PR 403] — Authentication Fields Added (`d2b72b6`)

### Added
- Additional authentication configuration fields to support expanded credential scenarios.

---

## [PR 383] — Combined Path Data Transfer (`954ecba`)

### Changed
- Updated data transfer initiation to use a combined path strategy (data address path + request path).

---

## [PR 378] — Security Trivy Fix + jackson-core Upgrade (`a181e2f`)

### Security
- Pinned `jackson-core` to `2.21.1` — fixes GHSA-72hv-8253-57qq (Number Length Constraint Bypass in Async Parser, affects `2.19.0`–`2.21.0`).

### Notes
- Only `jackson-core` was upgraded. `jackson-annotations` and `jackson-databind` have no `2.21.1` release.

---

## [Refactor] — HTTP Pull Data Plane Extension (`28d1717`)

### Changed
- Refactored `HttpPullDataPlaneExtension` for improved structure and testability.
- Enhanced and extended unit tests for the HTTP Pull extension.
- Dockerfile hardened: non-root user (`appuser`, UID `10100`), pinned `eclipse-temurin:17-jre-jammy` base.

---

## [PR 337] — EDC Upgrade 0.14 → 0.15.1 + Security Fixes (`d0f7699`)

### Changed
- Upgraded Eclipse Dataspace Connector from `0.14.x` to `0.15.1`.
- Applied security scan (Trivy) fixes.

---

## [PR 329] — Updated Release Logic (`5e29609`)

### Changed
- Updated CI/CD release pipeline configuration.

---

## [PR 315] — Vault Dependency (`6a97f99`)

### Added
- Added Hashicorp Vault (`edc.vault.hashicorp`) as an explicit dependency in `build.gradle.kts`.

---

## Initial Implementation

### Added
- `extensions/http-pull`: `HttpPullDataPlaneExtension`, `HttpPullProxyController`, `BackendAuthResolver`, `HttpPullExtensionConstants` with full unit test coverage.
- `extensions/s3`: `S3DataPlaneSupportExtension`, `S3ExtensionConstants` with unit tests.
- Multi-module Gradle build with Kotlin DSL and Shadow plugin fat JAR.
- Checkstyle enforcement.
- Two-stage Dockerfile.
- Security controls: path traversal prevention, SSRF validation, Vault-backed credential injection.
