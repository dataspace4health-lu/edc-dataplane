# API Reference: edc-dataplane

## Overview

The data plane exposes a single public HTTP endpoint through which data consumers retrieve data using EDC-issued bearer tokens. The endpoint handles two data source types automatically based on the token's embedded `DataAddress`.

**Base URL:** Configured via `edc.dataplane.proxy.public.endpoint`  
**Default Port:** `8185`  
**Default Path Prefix:** `/api/public`

---

## Authentication

All requests must include a valid EDC-issued bearer token in the `Authorization` header.

```
Authorization: Bearer <edc-token>
```

Tokens are issued by the EDC control plane after a successful contract negotiation and transfer process initiation. The token encodes the authorized `DataAddress` which determines what data is served and how.

---

## Endpoints

### Pull Data

**`GET /api/public/{path}`**

Retrieves data from the authorized backend. The `{path}` segment is optional and behaves differently per data type:

- For **HTTP** data sources: appended to the `baseUrl` + `path` from the DataAddress.
- For **S3** data sources: must be empty — sub-key navigation is not supported.

#### Request

| Element | Required | Description |
|---|---|---|
| `Authorization` header | ✅ | `Bearer <edc-token>` |
| `{path}` | ❌ | Additional path suffix (HTTP type only) |

#### Responses

| Status | Condition | Body |
|---|---|---|
| `200 OK` | Data retrieved successfully | Raw data stream (Content-Type from backend) |
| `400 Bad Request` | S3 path suffix provided, or invalid DataAddress (missing required fields) | `{"error": "<message>"}` |
| `401 Unauthorized` | Missing `Authorization` header | `{"error": "Authorization header is required"}` |
| `403 Forbidden` | Token invalid or SSRF check failed | `{"error": "Authorization failed"}` or `{"error": "Invalid request path"}` |
| `404 Not Found` | S3 object does not exist | `{"error": "S3 object not found"}` |
| `500 Internal Server Error` | Backend `baseUrl` not configured | `{"error": "Backend service not configured"}` |
| `502 Bad Gateway` | Backend unreachable or S3 error | `{"error": "Failed to contact backend service"}` or `{"error": "Failed to download S3 object"}` |

#### Example — HTTP Data Pull

```http
GET /api/public/patients/12345 HTTP/1.1
Host: dataplane.example.com
Authorization: Bearer eyJhbGciOiJSUzI1NiJ9...
```

**Response (200):**

```http
HTTP/1.1 200 OK
Content-Type: application/json
Content-Length: 412

{"id": "12345", "name": "..."}
```

#### Example — S3 Data Pull

```http
GET /api/public/ HTTP/1.1
Host: dataplane.example.com
Authorization: Bearer eyJhbGciOiJSUzI1NiJ9...
```

**Response (200):**

```http
HTTP/1.1 200 OK
Content-Type: application/octet-stream
Content-Length: 1048576
Content-Disposition: attachment; filename="dataset.csv"

<binary data stream>
```

---

## DataAddress Formats

The `DataAddress` is embedded in the EDC token and configured by the data provider in the control plane. The data plane reads these properties at request time.

### HTTP Data (`type: "HttpData"`)

| Property | Namespace | Required | Description |
|---|---|---|---|
| `baseUrl` | `edc:` | ✅ | Backend base URL (e.g. `https://api.example.com/v1`) |
| `path` | `edc:` | ❌ | Static path suffix appended before the consumer's request path |
| `authKey` | `edc:` or plain | ❌ | HTTP header name to inject for backend authentication |
| `authCode` | `edc:` or plain | ❌ | Direct header value (takes priority over `secretName`) |
| `secretName` | `edc:` or plain | ❌ | Vault secret key name (used when `authCode` is absent) |

**Backend auth resolution priority:**

```
authCode present  →  use authCode directly
authCode absent + secretName present  →  resolve from Vault
neither present   →  no auth header injected
authKey absent    →  no auth header injected (regardless of authCode/secretName)
```

**Vault secret format** (for `secretName`):

The Vault secret value must be a plain string to be used as the header value:

```
<header-value-string>
```

For example, if `authKey = "Authorization"` and the vault secret at `secretName = "my-api-token"` contains `Bearer abc123`, the data plane injects:

```
Authorization: Bearer abc123
```

#### Example DataAddress (HTTP)

```json
{
  "@type": "DataAddress",
  "type": "HttpData",
  "edc:baseUrl": "https://api.backend.example.com/v1",
  "edc:path": "patients",
  "edc:authKey": "X-API-Key",
  "edc:secretName": "backend-api-key-secret"
}
```

---

### S3 / MinIO Data (`type: "AmazonS3"`)

| Property | Required | Description |
|---|---|---|
| `bucketName` | ✅ | S3 bucket name |
| `region` | ✅ | AWS region (e.g. `eu-west-1`) |
| `objectName` | ✅ | Full S3 object key (e.g. `datasets/2024/data.csv`) |
| `endpointOverride` | ❌ | Custom S3-compatible endpoint URL (for MinIO) |
| `folderName` | ❌ | **Must NOT be set** — only single-object downloads supported |
| `objectPrefix` | ❌ | **Must NOT be set** — only single-object downloads supported |
| `keyName` | ❌ | EDC key name; if set, Vault is queried for AWS credentials |
| `accessKeyId` | ❌ | AWS access key ID (inline; used if `keyName` is absent) |
| `secretAccessKey` | ❌ | AWS secret access key (inline; used if `keyName` is absent) |

**Credential resolution priority:**

```
keyName present + Vault secret found  →  use Vault credentials (temporary or static)
keyName absent + accessKeyId & secretAccessKey present  →  use inline credentials
neither  →  AWS SDK default credential chain (IAM role, env vars, etc.)
```

**Vault secret format for S3** (`keyName`):

Temporary credentials (STS):
```json
{
  "accessKeyId": "ASIA...",
  "secretAccessKey": "...",
  "sessionToken": "...",
  "expiration": 1735689600
}
```

Static credentials:
```json
{
  "accessKeyId": "AKIA...",
  "secretAccessKey": "..."
}
```

#### Example DataAddress (S3 / MinIO with Vault credentials)

```json
{
  "@type": "DataAddress",
  "type": "AmazonS3",
  "bucketName": "ds4h-datasets",
  "region": "eu-west-1",
  "objectName": "cohort-2024/export.csv",
  "endpointOverride": "https://minio.internal.example.com",
  "keyName": "aws-s3-credentials"
}
```

#### Example DataAddress (S3 with inline credentials)

```json
{
  "@type": "DataAddress",
  "type": "AmazonS3",
  "bucketName": "ds4h-datasets",
  "region": "eu-west-1",
  "objectName": "cohort-2024/export.csv",
  "accessKeyId": "AKIAIOSFODNN7EXAMPLE",
  "secretAccessKey": "wJalrXUtnFEMI/K7MDENG/bPxRfiCYEXAMPLEKEY"
}
```

> ⚠️ Inline credentials in a DataAddress are stored in the control plane database. Use Vault-backed credentials (`keyName`) wherever possible.

---

## Error Response Format

All error responses use JSON with a single `error` field:

```json
{
  "error": "<human-readable error message>"
}
```

Content-Type for error responses: `application/json`

---

## Security Constraints

- **Path traversal is rejected**: Any request path containing `..`, `%2e`, `%2E`, or `//` is rejected with `SecurityException` (results in 500 if uncaught at the container level).
- **SSRF is prevented**: The constructed target URL is validated against the authorized `baseUrl` — scheme, host, port, and path prefix must all match.
- **S3 sub-key navigation is rejected**: Any non-empty path suffix for S3 assets returns `400 Bad Request`.
- **HTTP methods**: Only `GET` is supported. Other methods are not routed to this controller.

---

## Configuration Reference

| Property | Default | Description |
|---|---|---|
| `edc.dataplane.proxy.public.endpoint` | *(required)* | Publicly reachable URL reported to the control plane as the data plane's endpoint |
| `web.http.public.port` | `8185` | Listening port for the public API |
| `web.http.public.path` | `/api/public` | Path prefix for the public API |
| `edc.dataplane.aws.sink.chunk.size.mb` | `500` | S3 sink chunk size in MB (must be > 0) |
