# Security policy

## Reporting a vulnerability

Please do not open a public issue for a security problem. Report it privately to the maintainer with:

- affected version or commit,
- a minimal reproduction,
- impact and attack surface,
- whether the issue affects the CLI, API, model loading, or file handling.

## Scope

SaudiPlate is a local computer-vision library. It is not a hardened multi-tenant service.

Relevant risks include:

- untrusted image parsing in OpenCV,
- malicious ONNX files,
- unbounded upload sizes in the FastAPI service,
- path traversal in batch scripts,
- exposure of plate data or source images,
- denial of service through very large images or repeated inference.

## Deployment guidance

- Run the API behind a reverse proxy with upload limits and authentication.
- Do not expose the demo server directly to the public internet.
- Store model files and source images with least privilege.
- Treat plate readings as potentially identifying data.
- Log only what you need; avoid retaining raw images by default.
- Verify model checksums before loading a new bundle.

## Supported versions

Only the current 1.0.x release receives security fixes.
