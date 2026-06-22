# Troubleshooting

This document covers the most common runtime, configuration, and deployment issues encountered with the edc-dataplane service and how to resolve them.

---

## Table of Contents

- [HTTP Pull — Request Errors](#http-pull--request-errors)
- [S3 Download Issues](#s3-download-issues)
- [Vault Issues](#vault-issues)
- [Dataplane Self-Registration](#dataplane-self-registration)
- [Build and Packaging](#build-and-packaging)
- [Docker and Runtime Startup](#docker-and-runtime-startup)
- [Known Limitations](#known-limitations)

---

## HTTP Pull — Request Errors

### 401 Unauthorized — "Authorization header is required"

**Symptom:** The consumer receives a 401 response with `{"error": "Authorization header is required"}`.

**Cause:** The `Authorization` header is missing from the request entirely.

**Resolution:** Ensure the consumer includes the EDC-issued bearer token in every request:
```
Authorization: Bearer <edc-token>
```
The token is obtained from the EDC transfer process negotiation flow (the `endpoint.properties.authorization` field in the `TransferProcess` response).

---

### 403 Forbidden — "Authorization failed"

**Symptom:** The consumer receives a 403 response with `{"error": "Authorization failed"}`.

**Cause:** The bearer token is present but `DataPlaneAuthorizationService.authorize()` rejected it. Common reasons:
- Token has expired.
- Token was issued for a different dataplane endpoint URL.
- Token was issued by a different control plane than the one this dataplane is registered with.

**Resolution:**
1. Verify the token has not expired — renegotiate the transfer if needed.
2. Confirm `config.dataplaneProxyPublicEndpoint` in the Helm values matches the externally reachable URL of this dataplane's public API exactly (no trailing slash differences).
3. Confirm the dataplane is registered with the correct control plane (`config.dataplaneSelectorUrl`).

---

### 400 Bad Request — "S3 pull download does not support additional path segments"

**Symptom:** A consumer request to an S3-backed asset fails with 400.

**Cause:** The request URL contains a sub-path after the dataplane public endpoint. S3 single-object downloads do not support additional path navigation.

**Resolution:** S3 assets are single-object; the consumer must call the public endpoint with no extra path suffix. The `objectName` is fully specified in the `DataAddress` registered by the provider — consumers should not append paths.

---

### 500 Internal Server Error — "Backend service not configured"

**Symptom:** HTTP-typed asset returns 500 with `{"error": "Backend service not configured"}`.

**Cause:** The `DataAddress` resolved from the token has no `baseUrl` property (or it is blank).

**Resolution:** The data provider must ensure the asset's `DataAddress` includes a non-empty `edc:baseUrl` property. Verify the asset definition in the control plane management API:
```bash
curl -H "X-Api-Key: <api-key>" \
  https://<host>/edc/cp/management/api/v3/assets/<asset-id>
```
Check the `dataAddress` object for `"edc:baseUrl"`.

---

### 502 Bad Gateway — "Failed to contact backend service"

**Symptom:** HTTP-typed asset returns 502.

**Cause:** The dataplane proxy could not reach the configured backend URL. Possible reasons:
- Backend service is down or unreachable from the dataplane pod's network.
- DNS resolution failure for the backend hostname.
- Connection timeout.
- The backend URL is only reachable from within a specific Kubernetes namespace and the dataplane is deployed elsewhere.

**Resolution:**
1. Verify the backend URL is reachable from within the dataplane pod:
   ```bash
   kubectl exec -n <namespace> deploy/edc-dataplane -- curl -v <backend-url>
   ```
2. If the backend is a Kubernetes service, use the full internal DNS name: `http://<service-name>.<namespace>.svc.cluster.local:<port>/path`.
3. Check for network policies that might block egress from the dataplane pod.

---

### 403 Forbidden — "Invalid request path"

**Symptom:** A request to an HTTP-backed asset returns 403 with `{"error": "Invalid request path"}`.

**Cause:** The SSRF validation check failed. This happens when the constructed target URL (baseUrl + path) does not share the same scheme, host, or port as the registered `baseUrl`, or the path escapes the base path prefix.

**Resolution:**
1. Check that the `path` property in the `DataAddress` does not contain absolute URLs or protocol-relative paths.
2. Ensure the consumer's request sub-path does not escape the base URL's path prefix.
3. If the base URL contains literal brackets or other characters invalid in a URI (`[`, `]`, spaces), fix the asset's `DataAddress.baseUrl` — these cause URI parsing to fail and return 403.

---

### SecurityException — "Path traversal attempt detected"

**Symptom:** The request throws a `SecurityException` (visible in dataplane logs) and the consumer receives an error.

**Cause:** The request path contains `..`, `%2e%2e`, `%2E%2E`, or similar percent-encoded sequences, or consecutive double slashes (`//`).

**Resolution:** This is a security control, not a bug. The consumer must not include path traversal sequences. If a legitimate sub-path contains encoded dots (e.g., a filename like `report..pdf`), verify the encoding — a single encoded dot `%2e` in a filename is also rejected. If this causes problems for a legitimate use case, raise it as a feature request.

---

## S3 Download Issues

### 404 Not Found — "S3 object not found"

**Symptom:** S3 asset download returns 404.

**Cause:** The object does not exist at the specified `bucketName` / `objectName` in the `DataAddress`, or the bucket itself does not exist.

**Resolution:**
1. Verify the object exists:
   ```bash
   aws s3api head-object --bucket <bucket> --key <object-name> --endpoint-url <endpoint>
   ```
2. Confirm the `DataAddress` properties `bucketName` and `objectName` in the asset definition match exactly (case-sensitive).
3. Confirm the IAM credentials stored in Vault have `s3:GetObject` permission on the bucket.

---

### 400 Bad Request — "S3 pull download requires 'objectName'"

**Symptom:** S3 asset returns 400 with a message about a missing required field.

**Cause:** The `DataAddress` is missing one of the required fields: `bucketName`, `region`, or `objectName`. Alternatively, `folderName` or `objectPrefix` was set (multi-object selection is not supported).

**Resolution:** Ensure the `DataAddress` for every S3 asset includes exactly:
- `bucketName` — the S3 bucket name
- `region` — the AWS region (e.g., `eu-central-1`)
- `objectName` — the full object key (e.g., `datasets/2024/report.csv`)

Do **not** set `folderName` or `objectPrefix` — only single-object downloads are supported.

---

### 502 — S3 download fails silently / credentials error

**Symptom:** S3 download returns 502 or a 4xx S3 error code. Dataplane logs show an S3 exception.

**Cause:** AWS credentials are missing, invalid, or lack permissions.

**Resolution:**
1. Verify the Vault secret exists at the expected path. With the default Helm chart settings (`kvMountPath: secret`, `keyName: aws-cred`):
   ```bash
   vault kv get secret/aws-cred
   ```
2. The secret must have a `content` field containing a valid JSON string. See [Vault Issues — Wrong secret format](#wrong-vault-secret-format) below.
3. Verify the credentials have `s3:GetObject` (and `s3:ListBucket` if needed) on the bucket.
4. For MinIO: confirm the endpoint override in the `DataAddress` or check `ENDPOINT_OVERRIDE` configuration.

---

## Vault Issues

### Dataplane fails to start — Vault unreachable

**Symptom:** Dataplane pod CrashLoopBackOff or health check fails. Logs show Vault connection refused.

**Cause:** The Vault URL configured in `config.vault.url` is unreachable from the dataplane pod, or the Vault token is invalid/expired.

**Resolution:**
1. Confirm the Vault service is running:
   ```bash
   kubectl get pods -n <namespace> | grep vault
   ```
2. Verify the Vault URL is the correct Kubernetes internal address (e.g., `http://vault:8200`).
3. Confirm the Vault token in the referenced Kubernetes Secret is valid:
   ```bash
   kubectl get secret <tokenSecretName> -n <namespace> -o jsonpath='{.data.token}' | base64 -d
   vault token lookup <token>
   ```

---

### Wrong Vault secret format

**Symptom:** S3 download fails with 502, or backend auth header is not injected. Logs may show `Failed to deserialize AWS secret token` or similar.

**Cause:** The Vault secret at the expected path does not have the correct structure.

**S3 credentials — required format:**

The secret must be a KV v2 secret with a field named `content` containing a JSON string:
```bash
vault kv get secret/aws-cred
# The 'content' field should contain:
# {"edctype":"dataspaceconnector:secrettoken","accessKeyId":"<id>","secretAccessKey":"<key>"}
```

Write/fix it with:
```bash
vault kv put secret/aws-cred \
  content='{"edctype":"dataspaceconnector:secrettoken","accessKeyId":"<YOUR_ACCESS_KEY_ID>","secretAccessKey":"<YOUR_SECRET_ACCESS_KEY>"}'
```

**Backend auth header — required format:**

The secret referenced by `secretName` in the HTTP `DataAddress` must contain:
```json
{"name": "<http-header-name>", "value": "<header-value>"}
```

Example for an API key:
```bash
vault kv put secret/my-backend-auth \
  content='{"name":"X-Api-Key","value":"<YOUR_API_KEY>"}'
```

---

### Vault secret seeded after deployment — hook did not run

**Symptom:** Vault secret is missing even though `seedAwsSecret.enabled: true` was set.

**Cause:** The Vault seeding Job (`post-install,post-upgrade` hook) ran before the referenced Kubernetes Secret existed, or it was never triggered because the hook was added on an `helm upgrade` but the Job was already deleted.

**Resolution:**
1. Check the hook Job status:
   ```bash
   kubectl get jobs -n <namespace> | grep vault-aws-seed
   kubectl logs job/<release>-dataplane-vault-aws-seed -n <namespace>
   ```
2. If the Job failed because the K8s Secret was missing: create the Secret first, then run `helm upgrade` again — the hook will re-run with `before-hook-creation` delete policy.
3. Alternatively, seed the Vault secret manually (see `edc-dataplane/README.md` — S3 Credentials and Vault section).

---

## Dataplane Self-Registration

### Dataplane does not appear in the control plane's dataplane selector

**Symptom:** Transfers fail with "no dataplane available" errors from the control plane.

**Cause:** The dataplane self-registration init container failed, or `config.dataplaneSelectorUrl` points to the wrong control plane endpoint.

**Resolution:**
1. Check the init container logs:
   ```bash
   kubectl logs -n <namespace> deploy/edc-dataplane -c dataplane-registration
   ```
2. Verify `config.dataplaneSelectorUrl` uses the correct Kubernetes internal service name and port for the control plane's control API (default: `http://edc-controlplane:8093/edc/cp/control/api/v1/dataplanes`).
3. Verify `config.controlplaneReadinessUrl` resolves and returns a healthy status before the init container times out.
4. If using `make install`, the `Makefile` injects these URLs based on the release name — using raw `helm install` requires you to set them explicitly.

---

## Build and Packaging

### `./gradlew shadowJar` fails — class not found / resolution error

**Symptom:** Gradle build fails with dependency resolution errors.

**Resolution:**
1. Ensure you are using Java 17 or 21:
   ```bash
   java -version
   ```
2. Clear the Gradle cache and retry:
   ```bash
   ./gradlew clean shadowJar --refresh-dependencies
   ```
3. If behind a corporate proxy, configure `gradle.properties` with `systemProp.https.proxyHost` and `systemProp.https.proxyPort`.

---

### Tests fail with `ClassNotFoundException: Provider for jakarta.ws.rs.ext.RuntimeDelegate`

**Symptom:** Unit tests in `extensions/s3` fail with a JAX-RS runtime error.

**Cause:** The `jersey-common` JAX-RS runtime dependency is missing from the test classpath.

**Resolution:** This is already fixed in `extensions/s3/build.gradle.kts` with `testRuntimeOnly(libs.jersey.common)`. If you see this in a new test module, add the same dependency.

---

## Docker and Runtime Startup

### Container exits immediately — `Main class not found`

**Symptom:** Docker container exits with a `Main class not found` error.

**Cause:** The Shadow JAR was not built before the Docker image, or the JAR name does not match the `COPY` instruction in the Dockerfile.

**Resolution:**
1. Build the fat JAR first: `./gradlew shadowJar`
2. The JAR is produced at `build/libs/dataplane.jar` — verify it exists before building the Docker image.
3. Confirm the Dockerfile `COPY` instruction references the correct JAR path.

---

### Container starts but health check fails

**Symptom:** Pod is running but readiness probe fails. Logs show `Address already in use` or port binding errors.

**Cause:** Two instances of the dataplane may be running on the same node with the same host port binding, or the EDC runtime failed to initialize an extension.

**Resolution:**
1. Check for port conflicts:
   ```bash
   kubectl describe pod <pod-name> -n <namespace>
   ```
2. Review the full startup logs for EDC extension initialization errors:
   ```bash
   kubectl logs <pod-name> -n <namespace> --previous
   ```
3. Common initialization failure: Vault is unreachable at startup — the EDC Hashicorp Vault extension throws on first access. Ensure Vault is healthy before the dataplane starts.

---

## Known Limitations

| Limitation | Description | Workaround |
|---|---|---|
| GET only | The HTTP Pull proxy only supports `GET` requests. `POST`, `PUT`, and `DELETE` are not proxied. | Use a different transfer type for non-GET operations. |
| Single-object S3 downloads | The S3 extension supports only one object per transfer. `objectPrefix` and `folderName` are explicitly rejected. | Create one asset per S3 object. |
| No S3 sub-path navigation | Consumers cannot navigate within an S3 prefix — the full `objectName` must be known and set in the `DataAddress`. | The provider must register one asset per object, or implement a custom extension for prefix listing. |
| Integration tests absent for S3 path | No end-to-end S3 download test using a real MinIO container exists yet. | Run manual integration tests against a MinIO instance using the steps in `DEPLOYMENT.md`. |
