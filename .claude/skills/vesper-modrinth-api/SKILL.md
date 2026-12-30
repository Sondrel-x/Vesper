---
name: vesper-modrinth-api
description: Use the Modrinth v2 API - find versions, check hashes, download safely, stay within limits.
---

# Modrinth API

Base `https://api.modrinth.com/v2/`. In the launcher use `Net.java` and `Catalog.java`. For scripts use [modrinth.py](examples/modrinth.py):

- `modrinth.py versions lithium --mc 1.21.11`
- `modrinth.py jars <mods folder>`: known files and newer releases, in two requests

## Rules (Verified: Modrinth's API docs and live calls)
- Send a User-Agent that names the app, for example `VesperLauncher/2.2`. No personal data.
- 300 requests a minute per IP. On 429 wait `X-Ratelimit-Reset` seconds.
- 410 means this API version is gone. Stop, do not retry.
- Store project **ids**. Slugs can change.
- List parameters are JSON: `loaders=["fabric"]`, URL-encoded.
- Many files: one POST to `/version_files` with all hashes, not one request each.
- Reading needs no token. Never put a token in the app.
- Choose by game version, loader **and** `version_type`. The newest entry can be a beta, or for another version.
- Take the file marked `primary`, else the first.
- Check size and SHA-512 before the file gets its real name.
- "Newest" is not always right. Vesper pins Sodium 0.8.12 although 0.8.15 exists.

Endpoints: [endpoints.md](references/endpoints.md)

## Testing
`modrinth.py selftest` works offline: waiting on 429, stop on 410, damaged, too large and too short files, unsafe names. Do not run tests against the live API in CI.

## Compatibility
API v2 (2.7.0), checked live 2026-12-30.
