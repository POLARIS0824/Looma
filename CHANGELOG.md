English · [简体中文](CHANGELOG.zh-CN.md)

# Changelog

This file lists the notable changes in each release. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and versions follow [Semantic Versioning](https://semver.org/).

## [0.5.0] - 2026-12-23

### Added

- **Agent.** Rebuilt the vault assistant on Google ADK 2.2.0 with read-only tools (`search_notes`, `read_note`, `semantic_search`), streamed replies, thinking effort control, and one-tap **Save as note**.
- **On-device LiteRT-LM models.** Added resumable SHA-256 downloads for Gemma 4 E2B and E4B and SAF import for local `.litertlm` files in **Settings** > **Models & providers**. Includes GPU-first inference with persisted CPU fallback, Gemma 4 thinking channel and budget support, and low-memory lease coordination with `EmbeddingGemma`.
- **ADK sessions, compaction, skills, and memory.** Added per-vault persistent chat history (`RoomSessionService`), sliding-window context compaction (`EventsCompactionConfig`), built-in and `.looma/skills/` workflow guides (`SkillToolset`), and on-device cross-session recall (`AppSearchMemoryService` and `LoadMemoryTool`).
- **Cloud model providers.** Added connections for OpenAI Chat Completions, Anthropic Messages, and Gemini generateContent APIs, with presets for OpenAI, Anthropic, Gemini, DeepSeek, OpenRouter, and OpenCode Go. The Android Keystore encrypts API keys.
- **Vault sync.** Rebuilt two-way Cloudflare R2 and S3-compatible sync in `feature/sync/`, with first-sync preview, conflict copies, Obsidian Remotely Save compatibility, WorkManager foreground execution, list+write+delete connection checks, and `.looma/trash/` recovery for remote note deletions.
- **Bilingual documentation and demo vault.** Added Simplified Chinese translations for all user and architecture guides and upgraded `docs/sample-vault/` to 14 Chinese demo notes with 2 custom Agent skills.

### Fixed

- Sent `Accept-Encoding: identity` on S3 `HEAD` and `DELETE` requests, stripped RFC 9110 weak ETag prefixes (`W/"..."`) in `S3Client` and `S3XmlParser`, and rejected blank expected ETags before deleting remote objects.
- Kept SnakeYAML class names in R8 ProGuard rules so ADK `SkillToolset` parses `SKILL.md` frontmatter in release builds.
- Verified upload and delete permissions in the S3 connection test with a probe object.
- Reported queued, running, partial, canceled, and failed semantic index work accurately and stopped indexing when canceled.
- Propagated note indexing errors to callers instead of dropping them.
- Accepted vault folders picked from the Downloads provider.
- Started a new Agent session when switching to an incompatible model, protocol, thinking setting, or vault.
- Released old editor bindings when replacing note draft buffers.

## [0.4.0] - 2026-12-09

### Changed

- Reorganized the Android codebase into a feature-first layout (`core/*` and `feature/*`) with automated module boundary checks.
- Added Baseline Profiles and startup profiles, and resolved Compose recomposition, animation, and lazy-layout bottlenecks.
- Raised the minimum supported Android version to Android 9.0 (API 28).
- Simplified on-device semantic search embeddings to CPU-only LiteRT-LM inference and removed Firebase dependencies.
- Switched release builds to a new release signing key. Reinstall cleanly if you upgrade from an earlier signed build.

### Removed

- Omitted the Ask agent and S3/R2 two-way vault sync features from this release. Their guides stayed in `docs/guides/` as legacy references, and the S3 image host remained active.

### Fixed

- Waited for pending title commits and draft saves before opening a linked note or Weave target, preventing stale reads and conflict copies.
- Removed `StateFlow.value` reads inside navigation composition and retained all LiteRT-LM JNI classes in R8 ProGuard rules.

## [0.3.0] - 2026-11-30

### Changed

- The Ask agent can take up to 32 tool steps in every thinking effort. When it reaches the limit, it writes a final answer from what it found instead of failing.
- Tool output is limited by tokens instead of characters, so cloud models see about four times more text. A truncated result says how much it shows.
- `read_note` reads the whole note by default and reads long notes in parts with `offset`. The `.md` suffix is optional.
- `create_note` accepts any title and fixes it into a valid file name, and it can create the note in a folder with `folder`.
- `keyword_search`, `search_vault`, and `list_notes` accept any non-blank query and larger result counts.
- Anthropic connections can write answers up to 8192 tokens.
- The release APK contains only `arm64-v8a` native libraries, which cuts it from 72 MB to 30 MB.

### Fixed

- An unknown tool name or invalid tool arguments now return a message that helps the model correct the call.

## [0.2.0] - 2026-11-30

### Added

- **Ask this vault.** An agent answers questions from your notes with seven vault tools and cites note paths.
- On-device answers with Gemma 4 E2B and E4B through LiteRT-LM. Downloads resume and are checked by SHA-256.
- Firebase AI Logic model with an automatic route between Gemini Nano and the cloud.
- API connections for OpenAI-compatible, Anthropic, and Gemini providers, with streamed answers, thinking, and tool calls.
- Agent skills: three built-in skills, plus custom skills in `.looma/skills/`.
- Saved Ask history, and context compaction for long conversations.
- Semantic search with on-device EmbeddingGemma, with background indexing.
- **Weave connections**, which suggests related notes and inserts links.
- Two-way sync with Cloudflare R2 and S3-compatible storage, with a first-sync preview and conflict copies.
- S3 image host for inserted images.
- Note editor based on sora-editor.
- Predictive back, shared element transitions, and edge-to-edge layout.
- **About** screen in Settings.

### Fixed

- Rename relinks use paths relative to the vault.
- The local engine stays inside the context token limit of the model.
- S3 request signing normalizes the host, and the XML parser rejects XInclude.
- Agent tools and skills cannot read hidden paths such as `.looma/` and `.obsidian/`.

## [0.1.0] - 2026-11-14

### Added

- Local Markdown vault with folders, rename, move, and batch actions.
- Wiki links, aliases, backlinks, and link updates after a rename.
- Tags, keyword search with highlighted context, and search history.
- Edit and Read modes, a format toolbar, and autosave.
- LaTeX math, tables, task lists, and image embeds in Read mode.
- Trash with restore, permanent delete, and empty.
- Conflict copies when another app changes an open note.
- Material 3 Expressive theme with dynamic color and preset palettes.
- English and Simplified Chinese.

[0.5.0]: https://github.com/POLARIS0824/HUST-Software-Engineering-Project/compare/v0.4.0...v0.5.0
[0.4.0]: https://github.com/POLARIS0824/HUST-Software-Engineering-Project/compare/v0.3.0...v0.4.0
[0.3.0]: https://github.com/POLARIS0824/HUST-Software-Engineering-Project/compare/v0.2.0...v0.3.0
[0.2.0]: https://github.com/POLARIS0824/HUST-Software-Engineering-Project/compare/v0.1.0...v0.2.0
[0.1.0]: https://github.com/POLARIS0824/HUST-Software-Engineering-Project/releases/tag/v0.1.0
