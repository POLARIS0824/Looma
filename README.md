<div align="center">

<img src="docs/assets/logo.svg" width="96" alt="Looma logo">

# Looma

### Weave your thoughts.

Local-first Markdown notes for Android with on-device semantic search and a vault agent that works even offline.

Named after the loom, Looma weaves scattered ideas into a connected web — while every note stays a plain `.md` file in a folder you pick. Open the same folder in Obsidian and nothing changes.

[![Android CI](https://github.com/POLARIS0824/Looma/actions/workflows/android-ci.yml/badge.svg)](https://github.com/POLARIS0824/Looma/actions/workflows/android-ci.yml)
[![Latest release](https://img.shields.io/github/v/release/POLARIS0824/Looma?label=release)](https://github.com/POLARIS0824/Looma/releases/latest)
[![License: GPL v3](https://img.shields.io/badge/license-GPLv3-blue.svg)](LICENSE)
![Android 9.0+](https://img.shields.io/badge/Android-9.0%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.4-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203%20Expressive-4285F4?logo=jetpackcompose&logoColor=white)

English · [简体中文](README.zh-CN.md)

<a href="docs/assets/demo.mp4">
  <img src="docs/assets/demo.gif" width="720" alt="Looma 60-second promo preview showing plain Markdown vaults, LaTeX rendering, on-device semantic search, Weave connections, ADK vault agent, and R2/S3 sync">
</a>

[Watch the 60s promo video (1080p, with sound)](docs/assets/demo.mp4)

</div>

## Screenshots

| Home | Reading mode | Semantic search | Weave connections |
|:---:|:---:|:---:|:---:|
| <img src="docs/assets/screenshots/home.png" width="200" alt="Home screen with symmetrical folders and rich note cards"> | <img src="docs/assets/screenshots/note-read.png" width="200" alt="Reading mode with rendered LaTeX formula, interactive checklist, wiki links, and backlinks"> | <img src="docs/assets/screenshots/semantic-search.png" width="200" alt="On-device semantic search results for a query with no keyword match"> | <img src="docs/assets/screenshots/weave.png" width="200" alt="Weave sheet suggesting related notes with matching passages"> |
| **ADK Agent** | **Custom skills** | **Models & providers** | **Vault sync preview** |
| <img src="docs/assets/screenshots/agent.png" width="200" alt="Google ADK agent answer with expanded multi-step tool calls and vault citations"> | <img src="docs/assets/screenshots/skills.png" width="200" alt="Built-in and custom vault SKILL.md toggles"> | <img src="docs/assets/screenshots/models.png" width="200" alt="On-device Gemma 4 LiteRT-LM models and cloud API provider settings"> | <img src="docs/assets/screenshots/sync-preview.png" width="200" alt="First sync preview listing files to upload before syncing"> |
| **Vault sync** | **Source editing** | **Dark theme** | **Dark task list** |
| <img src="docs/assets/screenshots/sync.png" width="200" alt="Vault sync status after syncing 14 files with zero conflicts"> | <img src="docs/assets/screenshots/note-edit.png" width="200" alt="Edit mode with raw Markdown, wiki links, LaTeX math, and the format toolbar"> | <img src="docs/assets/screenshots/dark-home.png" width="200" alt="Home in the dark theme"> | <img src="docs/assets/screenshots/note-tasks.png" width="200" alt="Interactive task checklist in the dark theme"> |

## Features

**Your notes, your files**

- Every note is a UTF-8 `.md` file. Room stores only an index that Looma rebuilds from the files.
- Obsidian syntax works, including `[[wiki links]]`, `[[note|alias]]`, `![[image.png|300]]`, `#tags`, YAML frontmatter, and `$` and `$$` LaTeX math.
- Writes are atomic. If another app changes the same file, Looma saves a conflict copy and keeps both versions.
- Deleted notes move to `.looma/trash/` inside the vault, so you can restore them later.

**Markdown, beautifully rendered**

- Source editing runs on `sora-editor` with a configurable formatting toolbar and automatic debounced saves.
- Reading mode renders Markdown, `$` and `$$` LaTeX math, interactive task checklists, and embedded images.
- Inserted images save next to your notes by default. An optional S3 image bed uploads inserted images to an S3-compatible bucket and links them by URL.

**Search by meaning**

- Keyword search matches titles, bodies, and tags, and highlights the match in context.
- Semantic search embeds passages with EmbeddingGemma 2 on the device CPU through LiteRT-LM. The query "drink to make at home" finds the cold brew recipe.

**Ideas, woven together**

- **Weave connections** suggests unlinked related notes across languages and inserts a `[[link]]` after you preview it.
- Renaming a note rewrites every link that points to it. The **Backlinks** panel lists every note that links in.

**Ask your vault, even offline**

- Ask questions about your notes and get streamed replies with vault citations, thinking effort control, and one-tap **Save as note**. Under the hood, **Agent** runs on Google ADK 2.2.0 with read-only vault tools (`search_notes`, `read_note`, `semantic_search`).
- Run **Gemma 4 E2B**, **Gemma 4 E4B**, or an imported `.litertlm` file offline on your phone through LiteRT-LM, or connect cloud APIs (OpenAI Chat Completions, Anthropic Messages, and Gemini generateContent) in **Settings** > **Models & providers**.
- Conversations persist per vault through ADK's Room session service, long threads compact automatically, AppSearch indexes cross-session memory on the device, and `SkillToolset` loads built-in and `.looma/skills/` workflow guides.
- Looma encrypts API keys with the Android Keystore and keeps them on the device. Related note excerpts leave the phone only when you ask a cloud provider.

**Sync without an account**

- Two-way sync with Cloudflare R2 or any S3-compatible bucket using the same file layout as Obsidian Remotely Save (unencrypted).
- First sync previews uploads, downloads, and conflicts and deletes nothing. Remote note deletions move unchanged `.md` files into `.looma/trash/`.
- Sync runs in the background through WorkManager with a foreground progress notification.
- The Android Keystore encrypts vault sync and S3 image bed credentials with AES-256-GCM under separate keys.

**Material 3 Expressive**

- Dynamic color, preset palettes, dark mode, shape morphing, predictive back, and shared element transitions.
- English and Simplified Chinese, switchable in the app.

## Get started

1. Download the APK from [Releases](https://github.com/POLARIS0824/Looma/releases), or [build it from source](#build-from-source).
2. Open Looma and tap **Choose folder**.
3. Grant all-files access, then pick a folder in `Documents`. An existing Obsidian vault works.
4. Tap **Connect**.

To try Looma with sample notes, copy [`docs/sample-vault/`](docs/sample-vault) to your phone and pick that folder. It includes 14 Chinese demo notes and 2 custom Agent skills. The [getting started tutorial](docs/getting-started.md) walks through the first ten minutes.

## Build from source

You need JDK 25 and Android SDK Platform 37.

```bash
git clone https://github.com/POLARIS0824/Looma.git looma
cd looma/android
./gradlew assembleDebug
```

The APK is at `android/app/build/outputs/apk/debug/app-debug.apk`. On Windows, use `.\gradlew.bat`. See the [Android README](android/README.md) for tests and lint.

## Documentation

All user and architecture docs are available in English and Simplified Chinese. Start at the [documentation index](docs/README.md).

| Read this | Purpose |
|---|---|
| [Getting started](docs/getting-started.md) | Connect a vault, write a note, and run your first search |
| [Ask your notes with Agent](docs/guides/agent.md) | Configure on-device Gemma 4 or cloud providers, skills, history, and memory |
| [Sync with R2 or S3](docs/guides/sync.md) | Set up two-way vault sync, Obsidian Remotely Save, and the S3 image bed |
| [Use Looma with Obsidian](docs/guides/obsidian.md) | Share one vault between a computer and a phone |
| [Architecture](docs/architecture.md) | Understand how the packages, boundaries, and data flow fit together |
| [FAQ](docs/faq.md) | Find answers about permissions, privacy, and limits |
| [Changelog](CHANGELOG.md) | Review release history and upgrade notes |

## Tech stack

Kotlin 2.4, Jetpack Compose, Material 3 Expressive, Navigation 3, Room, DataStore, WorkManager, Ktor, Google ADK 2.2.0, [sora-editor](https://github.com/Rosemoe/sora-editor), [multiplatform-markdown-renderer](https://github.com/mikepenz/multiplatform-markdown-renderer), RaTeX, Coil 3, and LiteRT-LM.

## Repository layout

```text
android/    Android app, Gradle modules, and scripts
docs/       Bilingual user guides, architecture notes, sample vault, and images
windows/    Windows client (paused)
```

## Contributing

Bug reports, ideas, and pull requests are welcome. Read [CONTRIBUTING.md](CONTRIBUTING.md) before you open a pull request. Report security issues privately as described in [SECURITY.md](SECURITY.md).

## License

Looma is free software under the [GNU General Public License v3.0](LICENSE).
