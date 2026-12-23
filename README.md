<div align="center">

<img src="docs/assets/logo.svg" width="96" alt="Looma logo">

# Looma

**Local-first Markdown notes for Android with on-device semantic search.**

Your notes stay plain `.md` files in a folder you pick. Open the same folder in Obsidian and nothing changes.

[![Android CI](https://github.com/POLARIS0824/HUST-Software-Engineering-Project/actions/workflows/android-ci.yml/badge.svg)](https://github.com/POLARIS0824/HUST-Software-Engineering-Project/actions/workflows/android-ci.yml)
[![Latest release](https://img.shields.io/github/v/release/POLARIS0824/HUST-Software-Engineering-Project?label=release)](https://github.com/POLARIS0824/HUST-Software-Engineering-Project/releases/latest)
[![License: GPL v3](https://img.shields.io/badge/license-GPLv3-blue.svg)](LICENSE)
![Android 9.0+](https://img.shields.io/badge/Android-9.0%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.4-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203%20Expressive-4285F4?logo=jetpackcompose&logoColor=white)

English · [简体中文](README.zh-CN.md)

<img src="docs/assets/demo.gif" width="300" alt="Looma demo showing vault browsing, reading mode, and semantic search">

[Watch the full demo video (4.5 min)](docs/assets/demo.mp4)

</div>

## Screenshots

| Home | Reading mode | Semantic search | Weave connections |
|:---:|:---:|:---:|:---:|
| <img src="docs/assets/screenshots/home.png" width="200" alt="Home screen with recent notes, folders, and note cards"> | <img src="docs/assets/screenshots/note-read.png" width="200" alt="A note with rendered LaTeX, a code block, and backlinks"> | <img src="docs/assets/screenshots/semantic-search.png" width="200" alt="Semantic search results for a query with no keyword match"> | <img src="docs/assets/screenshots/weave.png" width="200" alt="Weave sheet that suggests related notes with a similarity score"> |
| **Tasks and tables** | **Source editing** | **Dark theme** | **Dark reading mode** |
| <img src="docs/assets/screenshots/note-tasks.png" width="200" alt="Reading mode with checkboxes, a table, and backlinks"> | <img src="docs/assets/screenshots/note-edit.png" width="200" alt="Edit mode with raw Markdown and the format toolbar"> | <img src="docs/assets/screenshots/dark-home.png" width="200" alt="Home in the dark theme"> | <img src="docs/assets/screenshots/dark-read.png" width="200" alt="Reading mode in the dark theme"> |

## Features

**Notes that stay yours**

- Every note is a UTF-8 `.md` file. Room stores only an index that Looma rebuilds from the files.
- Obsidian syntax works, including `[[wiki links]]`, `[[note|alias]]`, `![[image.png|300]]`, `#tags`, YAML frontmatter, and `$` and `$$` LaTeX math.
- Renaming a note rewrites every link that points to it. The **Backlinks** panel lists every note that links in.
- Writes are atomic. If another app changes the same file, Looma saves a conflict copy and keeps both versions.
- Deleted notes move to `.looma/trash/` inside the vault, so you can restore them later.

**Search by words or by meaning**

- Keyword search matches titles, bodies, and tags, and highlights the match in context.
- Semantic search embeds passages with EmbeddingGemma 2 on the device CPU through LiteRT-LM. The query "drink to make at home" finds the cold brew recipe.
- **Weave connections** suggests related notes and inserts a `[[link]]` after you preview it.

**Ask your notes**

- **Agent** runs on Google ADK with read-only vault tools (`search_notes`, `read_note`, `semantic_search`), streamed replies, thinking effort control, and one-tap **Save as note**.
- Run **Gemma 4 E2B**, **Gemma 4 E4B**, or an imported `.litertlm` file offline on this device through LiteRT-LM, or connect cloud APIs (OpenAI Chat Completions, Anthropic Messages, and Gemini generateContent) in **Settings** > **Models & providers**.
- Conversations persist per vault through ADK's Room session service, long threads compact automatically, AppSearch indexes cross-session memory on device, and `SkillToolset` loads built-in and `.looma/skills/` workflow guides.
- Looma encrypts API keys with the Android Keystore and keeps them on the device. Related note excerpts leave the phone only when you ask a cloud provider.

**Sync without an account**

- Two-way sync with Cloudflare R2 or any S3-compatible bucket using the same file layout as Obsidian Remotely Save (unencrypted).
- First sync previews uploads, downloads, and conflicts and deletes nothing. Remote note deletions move unchanged `.md` files into `.looma/trash/`.
- Sync runs in the background through WorkManager with a foreground progress notification.

**Editing and media**

- Source editing runs on `sora-editor` with a configurable formatting toolbar and automatic debounced saves.
- Inserted images save next to your notes by default. An optional S3 image bed uploads inserted images to an S3-compatible bucket and links them by URL.
- The Android Keystore encrypts vault sync and S3 image bed credentials with AES-256-GCM under separate keys.

**Built with Material 3 Expressive**

- Dynamic color, preset palettes, shape morphing, predictive back, and shared element transitions.
- English and Simplified Chinese, switchable in the app.

## Legacy features

The original **Ask** vault agent (with Firebase AI Logic and a custom agent loop) shipped in v0.2.0 to v0.3.0 and was removed in 0.4.0. The current **Agent** is rebuilt on Google ADK with on-device LiteRT-LM models, cloud providers, skills, persistent chat history, and local memory. For v0.2.0 to v0.3.0 Ask docs, see [Set up Ask (Legacy)](docs/guides/ask.md).

## Get started

1. Download the APK from [Releases](https://github.com/POLARIS0824/HUST-Software-Engineering-Project/releases), or [build it from source](#build-from-source).
2. Open Looma and tap **Choose folder**.
3. Grant all-files access, then pick a folder in `Documents`. An existing Obsidian vault works.
4. Tap **Connect**.

To try Looma with sample notes, copy [`docs/sample-vault/`](docs/sample-vault) to your phone and pick that folder. The [getting started tutorial](docs/getting-started.md) walks through the first ten minutes.

## Build from source

You need JDK 25 and Android SDK Platform 37.

```bash
git clone https://github.com/POLARIS0824/HUST-Software-Engineering-Project.git looma
cd looma/android
./gradlew assembleDebug
```

The APK is at `android/app/build/outputs/apk/debug/app-debug.apk`. On Windows, use `.\gradlew.bat`. See the [Android README](android/README.md) for tests and lint.

## Documentation

| Read this | Purpose |
|---|---|
| [Getting started](docs/getting-started.md) | Connect a vault, write a note, and run your first search |
| [Use Looma with Obsidian](docs/guides/obsidian.md) | Share one vault between a computer and a phone |
| [Architecture](docs/architecture.md) | Understand how the packages and data flow fit together |
| [Ask your notes with Agent](docs/guides/agent.md) | Add a model provider and chat with your vault |
| [Sync with R2 or S3](docs/guides/sync.md) | Set up two-way vault sync, Obsidian Remotely Save, and the S3 image bed |
| [FAQ](docs/faq.md) | Find answers about permissions, privacy, and limits |
| [Set up Ask (Legacy)](docs/guides/ask.md) | Legacy v0.2.0 to v0.3.0 vault agent guide |

## Tech stack

Kotlin 2.4, Jetpack Compose, Material 3 Expressive, Navigation 3, Room, DataStore, WorkManager, Ktor, Google ADK, [sora-editor](https://github.com/Rosemoe/sora-editor), [multiplatform-markdown-renderer](https://github.com/mikepenz/multiplatform-markdown-renderer), RaTeX, Coil 3, and LiteRT-LM.

## Repository layout

```text
android/    Android app, Gradle modules, and scripts
docs/       User guides, architecture notes, sample vault, and images
windows/    Windows client (paused)
```

## Contributing

Bug reports, ideas, and pull requests are welcome. Read [CONTRIBUTING.md](CONTRIBUTING.md) before you open a pull request. Report security issues privately as described in [SECURITY.md](SECURITY.md).

## License

Looma is free software under the [GNU General Public License v3.0](LICENSE).
