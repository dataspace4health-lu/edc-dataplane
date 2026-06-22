# memory-bank/productContext.md

# Product Context: edc-dataplane

## Why This Project Exists

The **Dataspace4Health (DS4H)** initiative builds a healthcare data space where organizations can share sensitive data under controlled, policy-enforced agreements. EDC (Eclipse Dataspace Connector) provides the protocol layer for negotiating data contracts, but its default data plane is too generic for DS4H's specific backend topology.

This custom data plane solves the following concrete problems:

1. **Backend credential injection**: DS4H backend services require authentication (Basic, Bearer, or API key). Credentials must never be exposed to data consumers — they are stored in Vault and injected transparently by the proxy.
2. **S3/MinIO support within HTTP Pull**: EDC's standard HTTP Pull only covers HTTP backends. DS4H stores many datasets in MinIO (S3-compatible), requiring a unified pull endpoint that auto-routes to S3.
3. **Security hardening**: The public proxy endpoint must prevent SSRF, path traversal, and token replay — concerns the EDC default implementation does not fully address.

## How It Works (Runtime Flow)

```
Consumer → [HTTP GET + EDC Bearer Token]
         → HttpPullProxyController (public endpoint)
         → DataPlaneAuthorizationService.authorize(token)
         → resolves DataAddress (type: HttpData or AmazonS3)
         
If type == AmazonS3:
    → S3ObjectDownloadService.download(dataAddress)
    → S3Client.getObject(bucket, key)
    → stream object bytes to consumer
    
If type == HttpData:
    → BackendAuthResolver.resolve(dataAddress)  [optional Vault lookup]
    → build target URL (baseUrl + path + request path)
    → validate URL (SSRF check: scheme/host/port/path prefix)
    → HttpClient.send(proxied GET) → stream response to consumer
```

## User Experience Goals

- **Data consumers** see a standard HTTP endpoint. They only need the EDC-issued token and know nothing about the backend topology.
- **Data providers** configure data addresses in the control plane (EDC catalog/asset). Backend credentials are stored once in Vault; no secrets pass through the data plane API.
- **Operators** deploy a single Docker image. Configuration is fully externalized via EDC config properties and environment variables.

## Problems It Does NOT Solve

- Contract negotiation and policy enforcement (handled by the control plane).
- Multi-part/streaming uploads (only GET is supported).
- Data transformation or format conversion.
