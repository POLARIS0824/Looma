# FAQ

## Why does Looma need all-files access?

Looma reads and writes `.md` files in place with `java.io.File`, so other apps such as Obsidian and Syncthing see the same files. The scoped storage APIs would force a copy of the vault or a slow document provider. Looma touches only the folder you connect.

On Android 8 to 10, Looma asks for the storage permission instead.

## Does Looma send my notes anywhere?

Not by default. These features send data off the phone only after you turn them on:

- **Vault sync** uploads files to the bucket you configure.
- **S3 image bed** uploads the images you insert.
- **Ask** with an API model or the Firebase cloud model sends your question and the related note passages to that provider.

The embedding model and the Gemma models run on the phone. Looma downloads them from Hugging Face once and checks each file with SHA-256.

## Which folders can I use as a vault?

Any folder on the phone's internal shared storage, such as `Documents/Notes`. The storage root, SD cards, and cloud provider folders do not work.

## Can I use an existing Obsidian vault?

Yes. See [Use Looma with Obsidian](guides/obsidian.md).

## Where are deleted notes?

In `.looma/trash/` inside the vault. Open **Trash** from the navigation menu to restore a note or delete it permanently.

## Why did a "conflicted copy" file appear?

Another app or a sync changed a note while you edited it. Looma kept both versions. Merge the text, then delete the copy.

## Which phones can install Looma?

The APK on the Releases page runs on 64-bit ARM phones (`arm64-v8a`) with Android 8.0 or later. That covers almost every phone sold since 2017. For an x86 emulator, Chromebook, or 32-bit phone, build `devRelease` or `debug` from source.

## Which phones can run the Gemma models?

Gemma 4 E2B needs about 2 GB of free memory while it answers, and Gemma 4 E4B needs about 3 GB. Looma marks a model as recommended only when the phone has enough RAM. On a phone with less memory, use an API model or the hybrid model.

## Why is Gemini Nano unavailable?

Gemini Nano needs AICore, which ships only on some recent phones. Emulators do not have it. Use the **Cloud** strategy or a Gemma model instead.

## Are there limits on file size?

Yes. A note can be up to 2 MiB, an inserted image up to 12 MiB, and a file name up to 72 characters.

## Is there an iOS or desktop app?

No. Looma is Android only. A Windows client is in the repository, but its development is paused.
