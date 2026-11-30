<div align="center">

<img src="docs/assets/logo.svg" width="96" alt="Looma logo">

# Looma

**Local-first Markdown notes for Android, with on-device AI that reads your vault.**

Your notes stay plain `.md` files in a folder you pick. Open the same folder in Obsidian and nothing changes.

[![Android CI](https://github.com/POLARIS0824/HUST-Software-Engineering-Project/actions/workflows/android-ci.yml/badge.svg)](https://github.com/POLARIS0824/HUST-Software-Engineering-Project/actions/workflows/android-ci.yml)
[![Latest release](https://img.shields.io/github/v/release/POLARIS0824/HUST-Software-Engineering-Project?label=release)](https://github.com/POLARIS0824/HUST-Software-Engineering-Project/releases/latest)
[![License: GPL v3](https://img.shields.io/badge/license-GPLv3-blue.svg)](LICENSE)
![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.4-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203%20Expressive-4285F4?logo=jetpackcompose&logoColor=white)

English · [简体中文](README.zh-CN.md)

<img src="docs/assets/demo.gif" width="300" alt="Looma demo: browse the vault, open a note, switch to reading mode, and run a semantic search">

[Watch the full demo video (4.5 min)](docs/assets/demo.mp4)

</div>

## Screenshots

| Home | Reading mode | Semantic search | Weave connections |
|:---:|:---:|:---:|:---:|
| <img src="docs/assets/screenshots/home.png" width="200" alt="Home screen with recent notes, folders, and note cards"> | <img src="docs/assets/screenshots/note-read.png" width="200" alt="A note with rendered LaTeX, a code block, and backlinks"> | <img src="docs/assets/screenshots/semantic-search.png" width="200" alt="Semantic search results for a query with no keyword match"> | <img src="docs/assets/screenshots/weave.png" width="200" alt="Weave sheet that suggests related notes with a similarity score"> |
| **Tasks and tables** | **Source editing** | **Ask this vault** | **On-device models** |
| <img src="docs/assets/screenshots/note-tasks.png" width="200" alt="Reading mode with checkboxes, a table, and backlinks"> | <img src="docs/assets/screenshots/note-edit.png" width="200" alt="Edit mode with raw Markdown and the format toolbar"> | <img src="docs/assets/screenshots/ask.png" width="200" alt="Ask screen that answers a question from vault notes"> | <img src="docs/assets/screenshots/local-models.png" width="200" alt="Model download screen with Gemma 4 E2B and E4B"> |
| **Dark theme** | **Dark reading mode** | **Agent skills** | **Model settings** |
| <img src="docs/assets/screenshots/dark-home.png" width="200" alt="Home in the dark theme"> | <img src="docs/assets/screenshots/dark-read.png" width="200" alt="Reading mode in the dark theme"> | <img src="docs/assets/screenshots/skills.png" width="200" alt="Skills sheet with three built-in skills"> | <img src="docs/assets/screenshots/models.png" width="200" alt="Models screen with Gemma 4 E2B as the default model"> |

In the Ask screenshot, Gemma 4 E2B answers offline on the device. It read `Journal/Weekly review.md` and listed the two open tasks.

## Features

**Notes that stay yours**

- Every note is a UTF-8 `.md` file. Room stores only an index that Looma rebuilds from the files.
- Obsidian syntax works: `[[wiki links]]`, `[[note|alias]]`, `![[image.png|300]]`, `#tags`, frontmatter, and `$` and `$$` math.
- Renaming a note rewrites every link that points to it. The **Backlinks** panel lists every note that links in.
- Writes are atomic. If another app changes the same file, Looma saves a conflict copy and keeps both versions.
- Deleted notes go to `.looma/trash/` inside the vault, so you can restore them.

**Search by words or by meaning**

- Keyword search matches titles, bodies, and tags, and highlights the match in context.
- Semantic search embeds passages with EmbeddingGemma on the device. The query "drink to make at home" finds the cold brew recipe.
- **Weave connections** suggests related notes and inserts a `[[link]]` after you preview it.

**Ask your notes**

- An agent answers from your vault with seven tools, such as `search_vault`, `read_note`, and `create_note`. Each answer cites the note paths it used.
- Pick the model that answers.
  - Gemma 4 E2B or E4B through LiteRT-LM, offline on the GPU or CPU.
  - Gemini through Firebase AI Logic, with an automatic route between Gemini Nano and the cloud.
  - Your own key for an OpenAI-compatible, Anthropic, or Gemini API.
- Add your own skills as `.looma/skills/<name>/SKILL.md` files in the vault.

**Sync without an account**

- Two-way sync with Cloudflare R2 or any S3-compatible bucket. The file layout matches Obsidian Remotely Save.
- The first sync shows a preview and deletes nothing.
- An optional S3 image host uploads the images you insert and links them by URL.
- The Android Keystore encrypts S3 keys and API keys with AES-256-GCM.

**Built with Material 3 Expressive**

- Dynamic color, preset palettes, shape morphing, predictive back, and shared element transitions.
- English and Simplified Chinese, switchable in the app.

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

| Read this | To |
|---|---|
| [Getting started](docs/getting-started.md) | Connect a vault, write a note, and run your first search |
| [Use Looma with Obsidian](docs/guides/obsidian.md) | Share one vault between desktop and phone |
| [Sync with R2 or S3](docs/guides/sync.md) | Set up two-way sync and the image host |
| [Set up Ask](docs/guides/ask.md) | Choose a model and write custom skills |
| [Architecture](docs/architecture.md) | Understand how the modules and data flow fit together |
| [FAQ](docs/faq.md) | Find answers about permissions, privacy, and limits |

## Tech stack

Kotlin 2.4, Jetpack Compose, Material 3 Expressive, Navigation 3, Room, DataStore, WorkManager, Ktor, [sora-editor](https://github.com/Rosemoe/sora-editor), [multiplatform-markdown-renderer](https://github.com/mikepenz/multiplatform-markdown-renderer), RaTeX, Coil 3, MediaPipe, ONNX Runtime, LiteRT-LM, and Firebase AI Logic.

## Repository layout

```text
android/    Android app, Gradle modules, and tools
docs/       User guides, architecture notes, sample vault, and images
windows/    Windows client (paused)
```

## Contributing

Bug reports, ideas, and pull requests are welcome. Read [CONTRIBUTING.md](CONTRIBUTING.md) before you open a pull request. Report security issues privately as described in [SECURITY.md](SECURITY.md).

## License

Looma is free software under the [GNU General Public License v3.0](LICENSE).
