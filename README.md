# edc-dataplane

Custom Eclipse Dataspace Connector (EDC) Data Plane for the **Dataspace4Health (DS4H)** project, developed and maintained by NTT Data.

This service extends the standard EDC data plane runtime with two custom extensions that enable secure, proxied data delivery to consumers over the **HTTP Pull** pattern — supporting both HTTP backend sources and Amazon S3 / MinIO object storage.

---

## Table of Contents

- [Overview](#overview)
- [Architecture](#architecture)
- [Modules](#modules)
- [Prerequisites](#prerequisites)
- [Build](#build)
- [Configuration](#configuration)
- [S3 Credentials and Vault](#s3-credentials-and-vault)
- [Running](#running)
- [Testing](#testing)
- [Documentation](#documentation)

---

## Overview

Data consumers in DS4H retrieve data by presenting an EDC-issued bearer token to this data plane's public endpoint. The data plane:

1. Validates the bearer token via `DataPlaneAuthorizationService`.
2. Routes to the correct backend based on `DataAddress.type`:
   - **`HttpData`** → proxies to a backend HTTP service, injecting credentials from Hashicorp Vault transparently.
   - **`AmazonS3`** → downloads the object from S3/MinIO and streams it to the consumer.

Consumers never see backend topology or credentials. All secrets stay in Vault or within the DataAddress.

---

## Architecture

See [`ARCHITECTURE.md`](ARCHITECTURE.md) for the full system design, component relationships, and key design decisions.

---

## Modules

| Module | Package | Description |
|---|---|---|
| `extensions/http-pull` | `com.nttdata.dataspace.dataplane.httppull` | Public proxy controller — handles HTTP Pull for both HTTP and S3 data types |
| `extensions/s3` | `com.nttdata.dataspace.dataplane.s3` | S3 download service — credential resolution, per-request endpoint override, object streaming |

---

## Prerequisites

| Tool | Version |
|---|---|
| Java (build) | JDK 17+ |
| Java (runtime) | JRE 17+ |
| Gradle | 8.x (wrapper included — `./gradlew`) |
| Docker | 20.x+ |

---

## Build

```bash
# Build the fat JAR
./gradlew shadowJar

# Build and tag the Docker image
docker build -t edc-dataplane:local .

# Run all tests
./gradlew test

# Run checkstyle
./gradlew checkstyleMain

# Aggregate test report
./gradlew allTests
```

The fat JAR is produced at `build/libs/dataplane.jar`.

---

## Configuration

All configuration is passed as EDC properties — environment variables or a `config.properties` file mounted at runtime.

### Required Properties

| Property | Description |
|---|---|
| `edc.dataplane.proxy.public.endpoint` | Publicly reachable base URL of this data plane (no trailing slash) |
| `web.http.public.port` | Port for the public API (default: `8185`) |
| `web.http.public.path` | Path prefix for the public API (default: `/api/public`) |

### S3 Extension

| Property | Description | Default |
|---|---|---|
| `edc.dataplane.aws.sink.chunk.size.mb` | S3 sink chunk size in MB | `500` |

> S3 client credentials and endpoint are now configured **per DataAddress** (see [`API.md`](API.md)).

### Hashicorp Vault

| Property | Description |
|---|---|
| `edc.vault.hashicorp.url` | Vault server URL |
| `edc.vault.hashicorp.token` | Vault access token |

See [`DEPLOYMENT.md`](DEPLOYMENT.md) for a complete environment variable reference.

---

## S3 Credentials and Vault

The S3 extension reads AWS credentials from HashiCorp Vault at transfer time. The credentials are looked up using the `keyName` value that arrives in the `DataAddress` of each transfer request.

### Vault secret path and format

The secret must be stored as a **KV v2** secret at:

```
<kvMountPath>/data/<keyName>
```

With the default Helm chart values (`kvMountPath: secret`, `keyName: aws-cred`) this is:

```
secret/data/aws-cred
```

The secret must contain a single field named `content` whose value is a **JSON string** in one of these formats:

**Permanent IAM credentials:**
```json
{
  "edctype": "dataspaceconnector:secrettoken",
  "accessKeyId": "<YOUR_ACCESS_KEY_ID>",
  "secretAccessKey": "<YOUR_SECRET_ACCESS_KEY>"
}
```

**Temporary STS credentials:**
```json
{
  "edctype": "dataspaceconnector:secrettoken",
  "accessKeyId": "<YOUR_ACCESS_KEY_ID>",
  "secretAccessKey": "<YOUR_SECRET_ACCESS_KEY>",
  "sessionToken": "<YOUR_SESSION_TOKEN>",
  "expiration": 1735689600
}
```

| Field | Required | Description |
|---|---|---|
| `edctype` | Yes | Must be `"dataspaceconnector:secrettoken"` |
| `accessKeyId` | Yes | AWS access key ID |
| `secretAccessKey` | Yes | AWS secret access key |
| `sessionToken` | No | AWS session token — only for temporary STS credentials |
| `expiration` | No | Token expiry as a Unix epoch integer (seconds) — only for STS credentials |

### Writing the secret manually (production / CLI)

**Vault CLI:**
```bash
vault kv put secret/aws-cred \
  content='{"edctype":"dataspaceconnector:secrettoken","accessKeyId":"<YOUR_ACCESS_KEY_ID>","secretAccessKey":"<YOUR_SECRET_ACCESS_KEY>"}'
```

With session token:
```bash
vault kv put secret/aws-cred \
  content='{"edctype":"dataspaceconnector:secrettoken","accessKeyId":"<YOUR_ACCESS_KEY_ID>","secretAccessKey":"<YOUR_SECRET_ACCESS_KEY>","sessionToken":"<YOUR_SESSION_TOKEN>","expiration":1735689600}'
```

**curl (Vault HTTP API):**
```bash
curl -s -X POST \
  -H "X-Vault-Token: $VAULT_TOKEN" \
  -H "Content-Type: application/json" \
  -d '{
    "data": {
      "content": "{\"edctype\":\"dataspaceconnector:secrettoken\",\"accessKeyId\":\"<YOUR_ACCESS_KEY_ID>\",\"secretAccessKey\":\"<YOUR_SECRET_ACCESS_KEY>\"}"
    }
  }' \
  http://vault:8200/v1/secret/data/aws-cred
```

### Automated seeding via the Helm chart

For non-production environments the `helm-edc-connector` Helm chart provides a `post-install,post-upgrade` hook Job that writes the secret into Vault automatically. See the **S3 AWS Credentials** section in `helm-edc-connector/README.md` for all four configuration options (Helm-managed K8s Secret, pre-existing K8s Secret, inline values, and manual production seeding).

> **Important:** When using the automated seeding with an existing Kubernetes Secret (`credentials.secret.create: false` + `credentials.secret.name`), the Secret **must exist in the namespace before `helm install/upgrade` is run**. The chart validates it at template-render time and the hook Job references it via `secretKeyRef` at Pod start time.

### DataAddress `keyName` wiring

The `keyName` in the Vault path is the value the data provider sets in the `DataAddress` when registering an S3 asset. In the Helm chart:

```yaml
dataplane:
  config:
    vault:
      seedAwsSecret:
        keyName: "aws-cred"   # must match the DataAddress keyName used when registering S3 assets
```

If you store credentials under a different key name, ensure the `DataAddress.keyName` of every S3 asset in the control plane matches.

---

## Running

```bash
docker run --rm \
  -e edc.dataplane.proxy.public.endpoint=https://dataplane.example.com \
  -e web.http.public.port=8185 \
  -e edc.vault.hashicorp.url=https://vault.example.com \
  -e edc.vault.hashicorp.token=<token> \
  -p 8185:8185 \
  edc-dataplane:local
```

---

## Testing

```bash
# Unit tests only
./gradlew test

# With coverage report
./gradlew test jacocoTestReport
```

Test reports are written to:
- JUnit XML: `build/reports/junit/xml/`
- HTML: `build/reports/junit/html/`
- JaCoCo: `build/reports/jacoco/`

---

## Documentation

| File | Description |
|---|---|
| [`ARCHITECTURE.md`](ARCHITECTURE.md) | System architecture, component diagram, design patterns |
| [`API.md`](API.md) | Public endpoint reference — authentication, DataAddress formats, error codes |
| [`DEPLOYMENT.md`](DEPLOYMENT.md) | Docker deployment, environment variables, health checks |
| [`SECURITY.md`](SECURITY.md) | Security policies, CVE mitigations, vulnerability reporting |
| [`CONTRIBUTING.md`](CONTRIBUTING.md) | Development workflow, coding standards, PR guidelines |
| [`CHANGELOG.md`](CHANGELOG.md) | Version history |
| [`TROUBLESHOOTING.md`](TROUBLESHOOTING.md) | Common issues and solutions |
| [`INFRASTRUCTURE.md`](INFRASTRUCTURE.md) | Helm / Kubernetes deployment reference |
