# Architecture

This page explains how Looma is built and why. It is for contributors who want a map before they read the code. For build commands, see the [Android README](../android/README.md).

## The one rule: files are the truth

Looma stores note content only in Markdown files. Room, the vector store, and DataStore hold data that Looma can rebuild from those files, plus settings.

This rule keeps a vault portable. You can edit it in Obsidian, sync it with Git, or delete the app, and nothing is lost. The cost is that Looma must handle files that change outside the app. Much of the data layer exists to handle that case safely.

## Modules

The Android project has five Gradle modules.

| Module | Contents |
|---|---|
| `:app` | UI, data layer, AI runtime, and sync. |
| `:markdown-core` | Pure Kotlin Markdown parsing: frontmatter, headings, tasks, wiki links, and math. No Android dependency. |
| `:embedding` | EmbeddingGemma loading and inference on the CPU or NPU. |
| `:markdown-benchmark` | JMH benchmarks for the parser. |
| `:embedding-benchmark` | Benchmarks and retrieval evaluation for embeddings. |

`markdown-core` has no Android dependency so that the parser runs in fast JVM tests and in benchmarks.

## Layers

```mermaid
flowchart TD
	UI["feature/* screens<br/>Compose + ViewModel"] --> Repo["Repositories<br/>NoteRepository, SemanticSearchRepository, SyncRepository"]
	Repo --> Files["Vault folder<br/>*.md files and .looma/"]
	Repo --> Index["Room: looma_index.db<br/>notes, tags, links, history, sync state"]
	Repo --> Vectors["SQLite vector store<br/>passage embeddings"]
	Ask["Ask agent loop"] --> Tools["Vault tools"]
	Tools --> Repo
	Ask --> Backends["Model backends<br/>LiteRT-LM, Firebase, API providers"]
```

- **UI.** Each screen in `feature/` has a ViewModel that exposes one `StateFlow` of UI state. Events go up, and state comes down.
- **Repositories.** `NoteRepository` is the only entry point for note, folder, and trash changes. Nothing else writes to the vault.
- **Dependency injection.** `LoomaApp` creates every repository with `by lazy`. The project has no DI framework, because one container is easy to read and has no code generation.

## Safe writes

Three mechanisms protect the vault from data loss.

1. **One writer per vault.** `VaultWriteCoordinator` gives each vault path a `Mutex`. Writes run in `NonCancellable`, so leaving a screen does not stop a write halfway.
2. **Optimistic concurrency.** `NoteRevision` is the SHA-256 of the file bytes that Looma read. Before a save, Looma checks that the file still has that hash. If another app changed the file, Looma writes a conflict copy and keeps both versions.
3. **A rename journal.** A rename that updates links touches many files. `VaultRelocation` writes a plan to `.looma/operations/` before it starts. After a crash, `recoverPending()` finishes the plan. If a plan cannot finish, Home asks the user to retry or abandon it.

## The index

`VaultIndexer` scans the vault breadth-first and compares each file's size and modification time with the index. It re-parses only the changed files. The index stores titles, tags, links, and task positions, so Home and the backlinks panel do not read every file.

## Semantic search

Looma splits each note into passages and embeds each passage with EmbeddingGemma. The vectors live in a separate SQLite file, so a model change can drop and rebuild them without a Room migration. A WorkManager job updates the vectors after notes change.

When **Semantic search** is on, Home ranks notes by vector similarity. **Weave connections** combines keyword and vector matches through `VaultEvidence` and labels each suggestion with the path that found it.

## Ask

`DefaultAgentRuntimeExecutor` is the only agent loop. It streams events from a model backend: text, thinking, tool calls, and errors.

- Read-only tools run in parallel in one step. `create_note` runs alone.
- When the loop reaches its step limit, the model writes a final answer without tools.
- At 75% of the context window, `SummarizationContextCompactor` summarizes older turns.

Every backend implements one interface, `LlmRuntimeBackend.stream()`. The local LiteRT-LM backend, Firebase, and the three API protocols share the same loop and tools.

### Memory on phones

A phone cannot always hold the embedding model and a 2 GB language model at the same time. `LocalModelSession` gives each model its own lock. On a low-memory device, the two models take turns. A semantic search during generation fails with `LocalModelBusyException`. The agent sees the error and can use `keyword_search` instead. `LoomaApp.onTrimMemory` releases idle models.

## Sync

`SyncPlanner` compares the local files, the remote objects, and the state saved after the last sync. It decides each upload, download, delete, and conflict before it changes anything. The planner is a pure function, so unit tests cover the hard cases without a network. `S3RequestSigner` signs requests with AWS Signature Version 4 on top of Ktor.

## Design system

The UI follows Material 3 Expressive with one main task per screen. [`android/DESIGN.md`](../android/DESIGN.md) lists the rules and the values that M3 does not define. The `verifyTypography` Gradle task fails the build when code outside the theme sets a font style directly.
