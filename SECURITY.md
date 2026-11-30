# Security policy

## Supported versions

Only the latest release gets security fixes.

| Version | Supported |
|---|---|
| 0.3.x | Yes |
| Older than 0.3 | No |

## Report a vulnerability

Do not open a public issue for a security problem.

Report it through [GitHub private vulnerability reporting](https://github.com/POLARIS0824/HUST-Software-Engineering-Project/security/advisories/new). Include the affected version, the steps to reproduce, and the impact you expect.

You get a reply within 7 days. After a fix ships, the advisory is published with credit to you, unless you ask to stay anonymous.

## Scope

These areas are in scope:

- Access to files outside the vault folder.
- Leaks of S3 keys, API keys, or note content to logs, backups, or other apps.
- Weak encryption of stored credentials.
- Path traversal in sync, import, rename, or the `create_note` tool.
- Prompt injection from a note that makes the Ask agent write or reveal data the user did not ask for.

These areas are out of scope:

- Attacks that need a rooted device or physical access to an unlocked phone.
- Problems in a third-party API provider or storage service.

## How Looma stores secrets

- S3 keys and API keys are encrypted with AES-256-GCM. The key lives in the Android Keystore.
- Notes are plain files in the folder you choose. Looma does not encrypt them.
- Debug builds allow cleartext HTTP only to `10.0.2.2` and `localhost`.
