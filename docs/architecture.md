English · [简体中文](architecture.zh-CN.md)

# Architecture

This page explains how Looma is built and why. It is for contributors who want a map before they read the code. For build and test commands, see the [Android README](../android/README.md).

## Files are the source of truth

Looma stores note content only in Markdown files. Room, the vector store, and DataStore hold derived indexes and settings that Looma can rebuild from those files.

This design keeps a vault portable. You can edit it in Obsidian, sync it with Syncthing or Git, or uninstall the app, and nothing is lost. The tradeoff is that Looma must handle files that change outside the app. Most of the storage layer exists to make external edits safe.

## Gradle modules

The Android project has two Gradle modules in `android/settings.gradle.kts`.

| Module | Contents |
|---|---|
| `:app` | Application code, UI, Markdown parser, storage layer, semantic search, vault assistant, two-way vault sync, and S3 image bed. |
| `:baselineprofile` | Macrobenchmark profile generator that writes startup and rendering profiles into `app/src/release/generated/baselineProfiles/`. |

## Package layout and boundaries

Source code under `android/app/src/main/java/com/example/looma/` splits into `core/`, `feature/`, and `navigation/`. The `verifyFeatureBoundaries` Gradle task enforces dependency rules on every `check` run.

```mermaid
flowchart TD
	Nav["navigation/<br/>LoomaRoute, LoomaNavGraph, LoomaNavigationRail"] --> Feature["feature/*<br/>home, note, search, agent, sync, imagebed, settings, vault"]
	Feature --> Core["core/*<br/>note, index, vault, markdown, model, localmodel, http, s3, security, ui"]
	Feature --> Provider["Model provider API<br/>configured by the user"]
	Core --> Files["Vault folder<br/>*.md files and .looma/"]
	Core --> IndexDb["Room: looma_index.db<br/>notes, tags, links"]
	Feature --> SearchDb["Room: looma_search.db<br/>search history, weave feedback"]
	Feature --> SyncDb["Room: looma_sync.db<br/>sync baselines and run state"]
	Feature --> AgentDb["ADK Room & AppSearch<br/>per-vault sessions and memory"]
	Feature --> Vectors["SQLite: PassageVectorStore<br/>768-dim passage embeddings"]
```

- **Boundary rules.** `core/*` cannot import `feature/*`. Features can import another feature only through its `api/` package (for example, `feature/imagebed/api/ImageInserter.kt`, `feature/note/api/NoteWeaveHost.kt`, and `feature/search/api/NoteSearch.kt`). `core/markdown/` cannot import `android.*` or `androidx.*`, so the parser runs in fast JVM tests. `core/note/` and `core/model/` cannot import `core/index/`.
- **UI.** Each screen in `feature/` has a ViewModel that exposes a single `StateFlow` of UI state. Events go up, and state flows down.
- **Navigation.** `LoomaRoute` defines `@Serializable` Navigation 3 routes: `VaultSetup`, `Home`, `Agent`, `ModelProviders`, `ModelProviderEdit`, `Trash`, `Settings`, `About`, `ImageBedSettings`, `SyncSettings`, `SemanticSearchSettings`, and `Note`. `LoomaNavigationRail` exposes four top-level destinations: **Notes**, **Agent**, **Trash**, and **Settings**.
- **Dependency injection.** `LoomaApp` wires every core service and feature module with `by lazy`. The project uses manual DI instead of a code-generating framework so the dependency graph stays readable in one file.

## Safe writes

Three mechanisms protect the vault from data loss.

1. **One writer per vault.** `VaultWriteCoordinator` assigns a `Mutex` to each canonical vault path. Writes run in `Dispatchers.IO + NonCancellable`, so leaving a screen does not stop a write halfway.
2. **Optimistic concurrency.** `NoteRevision` is the SHA-256 hash of the file bytes that Looma read. Before saving, `NoteFileStore` verifies that the file on disk still matches that hash. If another app changed the file, Looma writes a conflict copy and keeps both versions.
3. **A rename journal.** A rename or move that rewrites links touches many files. `VaultRelocation` writes a plan to `.looma/operations/` before it starts. After a crash, `recoverPending()` finishes the plan. If a plan cannot finish, Home lets the user retry or abandon it, moving abandoned plans to `.looma/abandoned-operations/`.

`NoteStore` in `core/note/` is the single write entry point for notes, folders, and trash.

## Index and search

`VaultScanner` and `NoteIndex` scan the vault breadth-first and compare each file's size and modification time with `looma_index.db` (`IndexDatabase`). Only changed files are re-parsed. The index stores titles, tags, links, and task positions so Home and the **Backlinks** panel do not read every file from disk.

`SearchDatabase` (`looma_search.db`) stores per-vault search history and **Weave connections** feedback (pinned and dismissed suggestions).

## On-device semantic search

Looma splits each note into passages and embeds them with `EmbeddingGemma` (`embeddinggemma-2-text-270m.litertlm`, 768 dimensions) through `litertlm-android` on the CPU (`Backend.CPU()`). The model is downloaded once from Hugging Face and verified with SHA-256.

Vectors live in `PassageVectorStore`, a separate SQLite database, so a model change can drop and rebuild vectors without a Room migration. WorkManager jobs (`SemanticSearchWorkers`) update vectors after notes change. `LocalModelSession` manages model lifetime and releases the engine when the app goes to the background or memory is tight (`LoomaApp.onTrimMemory`).

When **Semantic search** is on, Home ranks notes by passage similarity. **Weave connections** combines keyword and vector signals to suggest unlinked related notes and previews a `[[link]]` before inserting it.

## Vault assistant

`feature/agent/` holds the **Agent** chat screen, history and skills sheets, and unified model settings. `AdkAgentRuntime` runs a Google ADK 2.2.0 `LlmAgent` wrapped in an ADK `App` and `InMemoryRunner` with read-only vault tools (`search_notes`, `read_note`, `semantic_search`), ADK's `LoadMemoryTool`, and `SkillToolset`. The agent has no write tool. **Save as note** in the chat UI creates a new note through `NoteStore`.

- **On-device LiteRT-LM models.** `GenerationModelCatalog` reads `assets/models/generation.json` (Gemma 4 E2B and E4B). `LocalModelRepository` and `GenerationModelDownloadWorker` reuse `core/localmodel/ModelFileDownloader` for resumable SHA-256 downloads and support SAF `.litertlm` imports. `LocalModelEngineManager` initializes `Backend.GPU()` first with persisted fallback to `Backend.CPU()`, coordinates memory with `EmbeddingGemma` through `LocalModelSession.leaseGeneration`, and caches incremental KV conversations. `LiteRtLmAdkModel` implements the ADK `Model` interface with Gemma 4 `channels["thought"]` streaming, `ThinkingConfig` budgets, and constrained tool decoding.
- **Cloud providers.** `AgentProviderStore` keeps provider connections, models, disabled skill names, and the selected model in a Preferences DataStore file named `looma_agent`. Looma encrypts API keys with `CredentialCipher`. `AgentModelFactory` routes remote targets to `OpenAiChatModel`, `AnthropicMessagesModel`, or `GeminiContentModel` over `NativeModelClient` in `ProviderHttp.kt`.
- **Sessions, compaction, skills, and memory.** `RoomSessionService` persists conversations per vault (`userId = vaultId`). Cloud runs allow up to 8 agent steps and compact every 6 events (overlap 2); on-device runs allow up to 5 agent steps and compact every 4 events (overlap 1). `EventsCompactionConfig` uses `SafeEventSummarizer` so a summary failure does not break the turn. `LoomaSkillSource` combines ADK `AssetSkillSource` (`assets/skills/`) with `NewFileSystemSource` (`.looma/skills/`). `AppSearchMemoryService` indexes completed turns locally for cross-session recall.

## Vault sync

`feature/sync/` implements two-way sync with Cloudflare R2 and S3-compatible buckets. `SyncPlanner` is a pure function that compares local files, remote objects, and the baselines stored in `SyncDatabase` (`looma_sync.db`) to decide uploads, downloads, deletes, and conflicts. First sync never deletes files and requires a preview before running.

`SyncEngine` executes the plan over `core/s3/S3Client` using conditional headers (`If-None-Match: *` and `If-Match`) and `x-amz-meta-mtime` for Obsidian Remotely Save compatibility. `S3Client` sends `Accept-Encoding: identity` on object metadata and delete requests, normalizes RFC 9110 weak ETags (`W/"..."`), and rejects blank expected ETags before deleting remote objects. All local writes run through `VaultWriteCoordinator`, remote note deletions move unchanged `.md` files to `.looma/trash/` through `NoteStore.trashIf()`, and completed runs notify `NoteStore.applyExternalChanges()` so `NoteIndex` and `SemanticSearchRepository` refresh automatically without cross-feature imports. `SyncWorker` runs sync in the background as a WorkManager `dataSync` foreground service. `SyncPreferences` stores bucket settings in a `vault_sync` DataStore and encrypts S3 keys with `CredentialCipher`.

## Images and S3 image bed

`DefaultImageInserter` in `feature/imagebed/` reads inserted images up to 12 MiB, names each file by the first 16 hex characters of its SHA-256 hash, and saves it as a local attachment by default. When **S3 image bed** is configured, `S3ImageBedUploader` compresses the image, signs the upload request with AWS Signature Version 4 (`core/s3/S3RequestSigner.kt`) over Ktor, and inserts a Markdown link to the public URL. `CredentialCipher` in `core/security/` encrypts S3 keys with AES-256-GCM backed by the Android Keystore.

## Design system

The UI follows Material 3 Expressive with one primary task per screen. [`android/DESIGN.md`](../android/DESIGN.md) documents the rules and custom tokens. Two Gradle tasks run as part of `./gradlew check`:

- `verifyTypography` fails the build if Kotlin code outside `core/ui/theme/` and `core/ui/markdown/` hardcodes a font style.
- `verifyFeatureBoundaries` fails the build if any file violates the `core/` and `feature/` import rules.

## Evolution from v0.3.0 to v0.5.0

Releases v0.2.0 and v0.3.0 used five Gradle modules (`:app`, `:markdown-core`, `:embedding`, `:markdown-benchmark`, and `:embedding-benchmark`) and shipped a custom **Ask** agent loop with Firebase AI Logic. Release 0.4.0 reorganized the codebase into `:app` (`core/*` and `feature/*`) plus `:baselineprofile` and simplified embeddings to CPU-only LiteRT-LM. Release 0.5.0 restored full functional parity on the new architecture by rebuilding **Agent** on Google ADK 2.2.0 (with on-device LiteRT-LM Gemma 4 and cloud APIs) and rebuilding **Vault sync** in `feature/sync/`.
