# memory-bank/techContext.md

# Tech Context: edc-dataplane

## Core Platform

| Component | Version |
|---|---|
| Eclipse Dataspace Connector (EDC) | 0.15.1 |
| Java | 21 (JRE target, compiler source/target 17 via Gradle toolchain) |
| Gradle | 8.x (wrapper: `gradle-wrapper.properties`) |
| Docker base image | `eclipse-temurin:21-jre` |

## EDC BOM Dependencies

Declared in `build.gradle.kts` via EDC's published BOMs:

| BOM Alias | Purpose |
|---|---|
| `edc.bom.dataplane.base` | Core data plane runtime (signaling, selector, auth) |
| `edc.bom.dataplane.feature.sql` | SQL-backed state stores (PostgreSQL) |
| `edc.bom.dataplane.feature.http` | HTTP data plane features |
| `edc.bom.controlplane.base` | Control plane base (needed for selector registration) |
| `edc.vault.hashicorp` | Hashicorp Vault integration |

BOM version managed via `gradle/libs.versions.toml`:
```toml
[versions]
edc = "0.15.1"
```

## Key Library Dependencies

| Library | Version | Usage |
|---|---|---|
| AWS SDK v2 `s3` | `2.31.7` | S3/MinIO object download |
| AWS SDK v2 `sts` | `2.31.7` | STS (included transitively) |
| OpenTelemetry API | `1.46.0` | Tracing/metrics (EDC observability) |
| JUnit 5 (`junit-jupiter`) | `5.11.4` | Unit testing |
| Mockito | `5.15.2` | Mocking in unit tests |
| OkHttp MockWebServer | `4.12.0` | HTTP integration tests |
| Testcontainers | `1.20.6` | Container-based integration tests |
| RestAssured | `5.5.1` | REST API testing |
| AssertJ | `3.27.3` | Fluent assertions |

## Build System

- **Kotlin DSL** (`*.gradle.kts`) throughout.
- **Shadow plugin** (`com.github.johnrengelman.shadow`) — produces `build/libs/edc-dataplane.jar` fat JAR.
- **Checkstyle** — config at `config/checkstyle/checkstyle.xml`, enforced in CI.
- **Git attributes** — `.gitattributes` enforces LF line endings.
- Multi-module: root project + `extensions/http-pull` + `extensions/s3`. `extensions/common` directory exists but contains no source yet.

## Configuration Properties (Runtime)

All config is passed as EDC properties (environment variables or `config.properties`).

### S3 Extension (`extensions/s3`)
| Property | Constant | Required | Description |
|---|---|---|---|
| `s3.endpoint` | `S3ExtensionConstants.S3_ENDPOINT` | Yes (MinIO) | S3-compatible endpoint URL |
| `s3.region` | `S3ExtensionConstants.S3_REGION` | Yes | AWS region |
| `s3.access.key.id` | `S3ExtensionConstants.S3_ACCESS_KEY_ID` | Yes | Access key |
| `s3.secret.access.key` | `S3ExtensionConstants.S3_SECRET_ACCESS_KEY` | Yes | Secret key |

### DataAddress Properties (S3 type)
| Property | Source | Description |
|---|---|---|
| `bucketName` | DataAddress | S3 bucket name |
| `keyName` | DataAddress | S3 object key |

### DataAddress Properties (HTTP type)
| Property | Namespace | Description |
|---|---|---|
| `baseUrl` | `edc:` | Backend base URL |
| `path` | `edc:` | Optional path suffix from data address |
| `secretName` | DataAddress | Optional Vault secret name for backend auth |

### Vault Secret Format (for backend auth)
Vault secrets referenced by `secretName` must contain JSON:
```json
{"name": "<http-header-name>", "value": "<header-value>"}
```

## Docker Build

```dockerfile
# Builder stage
FROM gradle:8-jdk21 AS builder
COPY . /app
RUN gradle shadowJar --no-daemon

# Runtime stage
FROM eclipse-temurin:21-jre
COPY --from=builder /app/build/libs/edc-dataplane.jar /app/edc-dataplane.jar
RUN useradd -r edcuser
USER edcuser
ENTRYPOINT ["java", "-jar", "/app/edc-dataplane.jar"]
```

## Development Setup

```bash
# Build fat JAR
./gradlew shadowJar

# Run tests
./gradlew test

# Run checkstyle
./gradlew checkstyleMain

# Build Docker image
docker build -t edc-dataplane:local .
```

## Testing Infrastructure

- Unit tests: plain JUnit 5 + Mockito, no external dependencies.
- Integration tests: use `MockWebServer` (OkHttp) for HTTP backends; Testcontainers for S3 (MinIO image) when needed.
- Test files located in `src/test/java/...` mirroring the main source tree.

## CI/CD

- Hosted on Azure DevOps (`dev.azure.com/Dataspace4Health/DS4H`).
- Pipeline not present in this repository (defined elsewhere in DS4H infrastructure).
