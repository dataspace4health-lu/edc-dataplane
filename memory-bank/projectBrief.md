# memory-bank/projectBrief.md

# Project Brief: edc-dataplane

## Overview

Custom Eclipse Dataspace Connector (EDC) Data Plane implementation for the **Dataspace4Health (DS4H)** project, developed and maintained by NTT Data.

The repository extends the standard EDC data plane runtime with two custom EDC service extensions that enable secure, proxied data delivery to consumers over HTTP Pull, with support for both HTTP backend sources and Amazon S3 / MinIO object storage.

## Repository

- **Remote**: `git@ssh.dev.azure.com:v3/Dataspace4Health/DS4H/edc-dataplane`
- **Group**: `com.nttdata.dataspace`
- **Package root**: `com.nttdata.dataspace.dataplane`

## Core Goals

1. Expose a public HTTP endpoint through which data consumers can pull data using EDC-issued bearer tokens.
2. Proxy authenticated requests to backend HTTP services, injecting credentials stored in Hashicorp Vault.
3. Support direct download of S3/MinIO objects within the same public endpoint, using EDC token authorization.
4. Register the custom data plane with the EDC control plane via the standard signaling and selector APIs.
5. Package everything as a single deployable fat JAR inside a Docker container.

## Modules

| Module | Description |
|---|---|
| `extensions/http-pull` | Public proxy controller — HTTP Pull for HTTP and S3 data types |
| `extensions/s3` | S3 support — configures AWS client provider, downloads S3 objects |

## Scope Boundaries

- This repository is **data plane only**. Control plane functionality lives elsewhere in the DS4H ecosystem.
- No custom policy evaluation — standard EDC policy engine is used.
- No custom catalog or asset management — delegated to the control plane.
