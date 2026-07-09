# memory-bank/activeContext.md

# Active Context: edc-dataplane

## Current Work Focus

The `edc-dataplane` repository is a **stable, production-targeted runtime**. The extensions are implemented and tested. The primary ongoing concerns are:

1. **S3 credential model** — credentials are resolved per-request via three cascading strategies: `keyName` (Vault-backed), inline `accessKeyId`/`secretAccessKey` in the DataAddress, or AWS SDK default chain. Operators must ensure the correct strategy is configured for each asset.
2. **CVE patch cadence** — pinned versions for `jackson-core` (GHSA-72hv-8253-57qq), `jackson-databind` (CVE-2026-54512, CVE-2026-54513), Jetty (CVE-2026-2332), and Netty (CVE-2026-42583 and related) must be re-evaluated on each EDC BOM upgrade.
3. **GET-only proxy** — `HttpPullProxyController` only supports GET. If downstream consumers require POST/PUT data delivery, the proxy must be extended.

## Recent Changes

### PR 443 — AWS S3 Data Transfer Refactor

- **`S3ObjectDownloadService` relocated** from `extensions/http-pull` (`httppull` package) to `extensions/s3` (`s3` package) and made `public`.
- **`S3ObjectDownloadService` fully rewritten**:
  - Strict input validation: `bucketName`, `region`, `objectName` are required; `folderName` and `objectPrefix` are explicitly rejected (single-object download only).
  - Per-request credential resolution: `keyName` (Vault-backed JSON token) → inline `accessKeyId`/`secretAccessKey` in DataAddress → AWS SDK default credential chain.
  - Per-request `endpointOverride` support in DataAddress (replaces the previous static extension-level S3 endpoint config).
  - Typed HTTP error responses: `404` for `NoSuchKeyException`, status pass-through for `S3Exception`, `502` for unexpected errors.
  - `Content-Disposition` header derived from `objectName` path.
  - All error responses return JSON `{"error": "..."}`.
- **`S3DataPlaneSupportExtension` simplified**: no longer builds an `S3Client` or acts as `@Provider`. Now validates `sinkChunkSizeMb > 0` at startup and logs the list of supported DataAddress properties.
- **`HttpPullDataPlaneExtension` updated**:
  - Instantiates `S3ObjectDownloadService` directly via a cross-extension Gradle project dependency.
  - Registers the S3 type with `EndpointDataReferenceServiceRegistry`.
  - Enforces at startup that the injected `DataPlaneAuthorizationService` also implements `EndpointDataReferenceService`; throws `IllegalStateException` if not.
- **`S3ExtensionConstants` expanded**: added `MONITOR_PREFIX`, `S3_SINK_CHUNK_SIZE_MB_KEY`, `DEFAULT_SINK_CHUNK_SIZE_MB` (500 MB), `SUPPORTED_DATA_ADDRESS_PROPERTIES`.
- **`HttpPullExtensionConstants`**: added `HTTP_DATA_TYPE = "HttpData"`.
- **Security**: `jackson-databind` pinned to `2.21.4` (CVE-2026-54512, CVE-2026-54513 — polymorphic type validator PTV allow-list bypasses, both HIGH); Jetty pinned to `12.1.7` (CVE-2026-2332); Netty pinned to `4.1.135.Final` (CVE-2026-42583, CVE-2026-33870, CVE-2026-42584, CVE-2026-42587, CVE-2026-33871, CVE-2026-44249, CVE-2026-45416).
- **Tests**: New comprehensive `S3ObjectDownloadServiceTest` in `extensions/s3` (382 lines) replaced the old 125-line test in `extensions/http-pull`. New test `HttpPullDataPlaneExtensionTest.testInitializeWithNonEndpointDataReferenceServiceThrowsException` added. New path-normalization test added for `HttpPullProxyController`.

### Earlier changes (pre-PR 443 baseline)

- `jackson-core` pinned to `2.21.1` (GHSA-72hv-8253-57qq).
- Dockerfile hardened: non-root user (`appuser`, UID `10100`), pinned `eclipse-temurin:17-jre-jammy` base.
- `HttpPullDataPlaneExtension` refactored for improved structure and testability.
- EDC upgraded from `0.14.x` to `0.15.1`.
- HashiCorp Vault (`edc.vault.hashicorp`) added as an explicit dependency.

## Next Steps

- [ ] Add integration tests for the S3 download path using Testcontainers + MinIO.
- [ ] Evaluate support for additional HTTP methods (POST/PUT) in the proxy if required by downstream consumers.
- [ ] Review Jetty, Netty, jackson-core, and jackson-databind pins on next EDC BOM upgrade.
- [ ] Confirm `extensions/common` intent — currently empty; add shared utilities here when they emerge.

## Active Decisions and Considerations

### Per-request credential resolution order
`S3ObjectDownloadService` resolves AWS credentials in this order per request:
1. `keyName` in DataAddress → Vault KV v2 lookup → deserializes `edctype: dataspaceconnector:secrettoken` JSON.
2. Inline `accessKeyId` + `secretAccessKey` directly in DataAddress (for testing / non-Vault environments).
3. AWS SDK default credential chain (instance profile, environment variables, etc.).

This cascading approach means operators can mix credential strategies across assets without changing the extension.

### `S3DataPlaneSupportExtension` no longer owns the S3 client
After PR 443, `S3DataPlaneSupportExtension` does not build or provide an `S3Client`. The `S3ObjectDownloadService` builds a per-request `S3Client` using the credentials resolved from the DataAddress. This eliminates the need for extension-level S3 endpoint or credential configuration.

### `HttpPullDataPlaneExtension` enforces `EndpointDataReferenceService` contract
If the EDC BOM or configuration provides a `DataPlaneAuthorizationService` that does not implement `EndpointDataReferenceService`, the data plane will fail fast at startup with `IllegalStateException`. This is intentional — the extension cannot register the S3 type with the EDR registry without this interface.

### Strict single-object S3 download
`folderName` and `objectPrefix` are explicitly rejected by the S3 download service. This is intentional: the data plane serves individual objects over HTTP, not folder or prefix listings. If consumers need multi-object access, the asset must be registered as a zip or the data address must point to a single object.

### Path sanitization without regex
The `HttpPullProxyController` path sanitizer rejects `..`, `%2e%2e`, and double slashes without using regular expressions. This is a deliberate anti-ReDoS measure. Any future path validation additions should follow the same character-by-character inspection pattern.

## Important Patterns and Preferences

- All new extensions follow the `ServiceExtension` + Java SPI registration pattern (`META-INF/services/org.eclipse.edc.spi.system.ServiceExtension`).
- Constants go in a dedicated `*Constants` class per extension.
- Security checks (path sanitization, SSRF) are implemented without regex to avoid ReDoS.
- Test naming convention: `<ClassUnderTest>Test.java` in the mirrored test package.
- No Spring — EDC's own DI (`@Inject`, `@Provider`) is used exclusively.
- Vault secrets for S3 credentials are stored as KV v2 with a `content` field containing a JSON string.

## Learnings and Insights

- The `S3ObjectDownloadService` must be in `extensions/s3` (not `extensions/http-pull`) because the `extensions/s3` Gradle module owns the AWS SDK dependencies. Cross-module wiring is done via a Gradle project dependency in `http-pull/build.gradle.kts`.
- `DataPlaneAuthorizationService` in EDC 0.15.1 implements `EndpointDataReferenceService`. The startup guard exists to catch future EDC versions that might separate these interfaces.
- Per-request `S3Client` creation (rather than a shared client) is intentional: it allows per-request `endpointOverride` and per-request credentials, which are essential for multi-tenant or multi-region deployments.
