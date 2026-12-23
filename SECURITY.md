# Security policy

## Supported versions

Only the latest release receives security fixes.

| Version | Supported |
|---|---|
| Latest release | Yes |
| Earlier releases | No |

## Report a vulnerability

Do not open a public issue for a security problem.

Report it through [GitHub private vulnerability reporting](https://github.com/POLARIS0824/HUST-Software-Engineering-Project/security/advisories/new). Include the affected version, the steps to reproduce the issue, and the expected impact.

You receive a reply within 7 days. After a fix ships, the advisory is published with credit to you unless you ask to stay anonymous.

## Scope

These areas are in scope:

- Access to files outside the connected vault folder.
- Leaks of S3 credentials, model provider API keys, or note content to logs, backups, or other apps.
- Weak encryption of stored credentials.
- Path traversal in file rename, move, attachment import, or trash restore.

These areas are out of scope:

- Attacks that require a rooted device or physical access to an unlocked phone.
- Vulnerabilities in a third-party storage service.

## How Looma stores secrets

- Looma encrypts **Vault sync** credentials, S3 image bed credentials, and **Agent** API keys with AES-256-GCM using separate keys in the Android Keystore.
- Notes stay plain UTF-8 files in the folder you choose. Looma does not encrypt note files.
- Debug builds allow cleartext HTTP only to `10.0.2.2` and `localhost` for local testing.
