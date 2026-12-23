# FAQ

## Why does Looma need all-files access?

Looma reads and writes `.md` files in place with `java.io.File`, so other apps such as Obsidian and Syncthing see the same files. Scoped storage APIs would force a copy of the vault or a slow document provider. Looma touches only the folder you connect.

On Android 9 and 10, Looma asks for the storage permission instead.

## Does Looma send my notes anywhere?

Not by default. Looma has no account system and no analytics. Network traffic happens only when you opt in to one of these actions:

- **Semantic search model download.** Looma fetches the EmbeddingGemma 2 model file (about 165 MB) once from Hugging Face and verifies its SHA-256 hash. After download, indexing and search run offline on your phone's CPU.
- **Agent.** When you ask a question with a model provider configured, Looma sends your prompt, related note excerpts, and tool results to that provider. Nothing leaves the device until you ask. Looma stores API keys encrypted on the device.
- **Vault sync.** When you configure R2 or S3 sync and start a sync, Looma exchanges vault files with your bucket.
- **S3 image bed.** Looma uploads images you insert to the S3-compatible bucket you configure.

## Which folders can I use as a vault?

Any folder on the phone's internal shared storage, such as `Documents/Notes`. The storage root, SD cards, and cloud provider folders do not work.

## Can I use an existing Obsidian vault?

Yes. See [Use Looma with Obsidian](guides/obsidian.md).

## Where are deleted notes?

Deleted notes move to `.looma/trash/` inside the vault. Open **Trash** from the navigation menu to restore a note or delete it permanently.

## Why did a "conflicted copy" file appear?

Another app or a file sync tool changed a note while you edited it. Looma kept both versions. Merge the text, then delete the copy.

## Which phones can install Looma?

The release APK runs on 64-bit ARM phones (`arm64-v8a`) with Android 9.0 or later. That covers almost every phone sold since 2018. For an x86 emulator, Chromebook, or 32-bit phone, build `devRelease` or `debug` from source.

## What happened to Ask?

The original **Ask** vault agent (with Gemma 4, Firebase AI Logic, and agent skills) shipped in v0.2.0 to v0.3.0 and was removed in 0.4.0. The current **Agent** is a separate assistant that uses a model API you configure in **Settings** > **Model providers**. See [Ask your notes with Agent](guides/agent.md). The legacy [Ask guide](guides/ask.md) stays available for reference. Two-way R2 and S3 **Vault sync** and **S3 image bed** are active; see [Sync with R2 or S3](guides/sync.md).

## Are there limits on file size?

Yes. A note can be up to 2 MiB, an inserted image up to 12 MiB, and a file name up to 72 characters.

## Is there an iOS or desktop app?

No. Looma is Android only. A Windows client exists in the repository, but its development is paused.
