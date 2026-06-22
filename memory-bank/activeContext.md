# memory-bank/activeContext.md

# Active Context: edc-dataplane

## Current Work Focus

Memory Bank initialization — documenting the existing codebase state for the first time. No active feature development in progress at this snapshot.

## Recent Changes

- Memory Bank created (all six core files) to establish baseline project knowledge.
- Codebase is at commit `baba75542326ff92a6bed17f7cc08bb2ad2d78f4`.

## Current State of Each Module

### extensions/http-pull
- `HttpPullDataPlaneExtension` — registers controller and auth resolver; fully implemented.
- `HttpPullProxyController` — catch-all GET proxy with token auth, path sanitization, SSRF protection, and S3 routing; fully implemented.
- `BackendAuthResolver` — Vault-backed auth header resolver; fully implemented.
- `HttpPullExtensionConstants` — constants (`S3_DATA_TYPE`, web service context alias); fully implemented.
- Unit tests exist for all three main classes.

### extensions/s3
- `S3DataPlaneSupportExtension` — builds and registers `S3Client` and `S3ObjectDownloadService`; fully implemented.
- `S3ObjectDownloadService` — downloads S3 objects and streams them as JAX-RS responses; fully implemented.
- `S3ExtensionConstants` — config property name constants; fully implemented.
- Unit tests exist for both main classes.

### extensions/common
- Directory exists but contains **no source files** yet. Reserved for future shared utilities.

## Known Issues / Open Questions

1. **`extensions/common` is empty** — if shared utilities are needed (e.g., common error handling, shared test fixtures), they should be placed here.
2. **S3 sub-key navigation not supported** — the proxy rejects requests with extra path segments for S3 addresses. If use cases require browsing within a prefix, this needs extension.
3. **HTTP methods limited to GET** — the proxy only supports GET. POST/PUT data transfer is not implemented.
4. **No integration test for S3 path rejection** — unit tests cover the happy path and error cases, but an end-to-end rejection test with a real S3 address is absent.
5. **Docker build steps in `Dockerfile` should be verified** — the actual Dockerfile content should be confirmed against the documented pattern in `techContext.md`.

## Next Steps (if resuming development)

- [ ] Verify `extensions/common` intent — should shared utilities be added here?
- [ ] Review open security findings from any previous code review.
- [ ] Add integration tests for the S3 download path using Testcontainers + MinIO.
- [ ] Confirm Dockerfile matches the two-stage build pattern documented in `techContext.md`.
- [ ] Evaluate support for additional HTTP methods if required by downstream consumers.

## Important Patterns and Preferences

- All new extensions follow the `ServiceExtension` + Java SPI registration pattern.
- Constants go in a dedicated `*Constants` class per extension.
- Security checks (path sanitization, SSRF) are implemented without regex to avoid ReDoS.
- Test naming convention: `<ClassUnderTest>Test.java` in the mirrored test package.
- No Spring — EDC's own DI (`@Inject`, `@Provider`) is used exclusively.

## Key Decisions Made

| Decision | Rationale |
|---|---|
| Use `java.net.http.HttpClient` for proxy | Avoids dependency conflict with EDC's HTTP stack |
| Reject `..` and `%2e` in path sanitizer | Defense against path traversal without regex (ReDoS risk) |
| Vault secret stored as JSON `{name, value}` | Supports arbitrary header names, not just `Authorization` |
| Single fat JAR via Shadow plugin | Simplifies container image — one file to copy and run |
| `S3_DATA_TYPE = "AmazonS3"` discriminator | Matches EDC's existing S3 `DataAddress.type` convention |
