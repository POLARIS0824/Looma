English · [简体中文](faq.zh-CN.md)

# FAQ

## Why does Looma need all-files access?

Looma reads and writes `.md` files in place with `java.io.File`, so other apps such as Obsidian and Syncthing see the same files. Scoped storage APIs would force a copy of the vault or a slow document provider. Looma touches only the folder you connect.

On Android 9 and 10 (API 28 and 29), Looma asks for `READ_EXTERNAL_STORAGE` and `WRITE_EXTERNAL_STORAGE` instead. On Android 11 and later, Looma requests `MANAGE_EXTERNAL_STORAGE`.

## Does Looma send my notes anywhere?

Not by default. Looma has no account system and no analytics. Network traffic happens only when you opt in to one of these actions:

- **On-device model downloads.** Looma fetches EmbeddingGemma 2 (about 165 MB) for semantic search and optional Gemma 4 E2B or E4B models for on-device Agent answers once from Hugging Face and verifies their SHA-256 hashes. After download, indexing, search, and on-device Agent inference run offline.
- **Cloud Agent providers.** When you ask a question with a cloud model provider selected, Looma sends your prompt, related note excerpts, and tool results to that provider. Nothing leaves the device when you use an on-device model. Looma stores API keys encrypted on the device.
- **Vault sync.** When you configure R2 or S3 sync and start a sync, Looma exchanges vault files with your bucket.
- **S3 image bed.** Looma uploads images you insert to the S3-compatible bucket you configure.

## Which folders can I use as a vault?

Any folder on the phone's internal shared storage, such as `Documents/Notes`. The storage root, SD cards, and cloud provider folders do not work.

## Can I use an existing Obsidian vault?

Yes. See [Use Looma with Obsidian](guides/obsidian.md).

## Can Vault sync and the S3 image bed share one R2 or S3 bucket?

Yes. Give each feature a non-overlapping prefix in the same bucket, such as `vault/` for **Vault sync** and `images/` for the **S3 image bed**.

## Where are deleted notes?

Deleted notes move to `.looma/trash/` inside the vault. Open **Trash** from the navigation menu to restore a note or delete it permanently.

## Why did a "conflicted copy" file appear?

Another app or a file sync tool changed a note while you edited it, or both local and remote copies changed between syncs. Looma kept both versions. Merge the text, then delete the copy.

## Which phones can install Looma?

The release APK runs on 64-bit ARM phones (`arm64-v8a`) with Android 9.0 or later. That covers almost every phone sold since 2018. For an x86 emulator, Chromebook, or 32-bit phone, build `devRelease` or `debug` from source.

## What changed between Ask in v0.3.0 and Agent in v0.5.0?

The v0.3.0 **Ask** feature used a custom agent loop and Firebase AI Logic. Release 0.5.0 replaces it with **Agent** built on Google ADK 2.2.0. **Agent** supports on-device LiteRT-LM Gemma 4 models, cloud API providers, per-vault Room chat history, skills, sliding-window context compaction, and local AppSearch cross-session memory, without Firebase dependencies. It uses read-only vault tools and saves answers only when you tap **Save as note**. See [Ask your notes with Agent](guides/agent.md).

## Are there limits on file size?

Yes. The limits below are enforced in the code:

- **Markdown note:** 2 MiB (`MAX_MARKDOWN_BYTES`).
- **Inserted image:** 12 MiB (`MAX_IMAGE_BYTES`).
- **Synced file:** 100 MiB (`SyncFileFilter.MAX_SYNC_FILE_BYTES`).
- **Note or folder name:** 72 characters, excluding the `.md` suffix (`VaultPathRules.MAX_NAME_LENGTH`).

## Is there an iOS or desktop app?

No. Looma is Android only. A Windows client exists in the repository, but its development is paused.
