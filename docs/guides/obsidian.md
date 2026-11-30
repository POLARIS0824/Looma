# Use Looma with Obsidian

Looma and Obsidian read the same folder of Markdown files. This guide shows how to share one vault between Obsidian on a computer and Looma on Android.

## Pick a way to move files

Looma edits files on the phone. Something else must copy those files to your computer. Use one of these options.

- **R2 or S3 with Remotely Save.** Looma syncs with a bucket, and the Obsidian Remotely Save plugin syncs the same bucket. See [Sync with R2 or S3](sync.md).
- **A file sync app.** Syncthing or a similar app keeps a phone folder and a computer folder the same.
- **Git.** Termux or a Git client commits the folder on the phone.

## Connect the vault on the phone

1. Put the vault in a folder under `Documents` on the phone's internal storage. Looma cannot use the storage root, an SD card, or a cloud provider folder.
2. In Looma, open **Settings** > **Change vault**, tap **Change**, and select the folder.
3. Tap **Connect**.

Looma indexes the folder. Your files do not change.

## What works the same

| Feature | Syntax | In Looma |
|---|---|---|
| Wiki link | `[[Note]]`, `[[Note\|alias]]`, `[[Note#Heading]]` | Tap to open the note. Rename updates links. |
| Embedded image | `![[photo.png]]`, `![[photo.png\|300]]` | Rendered at the given width. |
| Markdown link | `[text](Folder/Note.md)` | Tap to open. |
| Tag | `#project`, `#project/android` | Shown on cards and searchable. |
| Frontmatter | `---` YAML block at the top | Hidden in Read mode. |
| Math | `$x^2$`, `$$...$$` | Rendered with LaTeX. Currency such as `$5` stays text. |
| Task | `- [ ]`, `- [x]` | Tap the checkbox to toggle it. |
| Table, code block, quote | GitHub Flavored Markdown | Rendered. |

## What Looma ignores

- Folders whose names start with `.`, such as `.obsidian/` and `.trash/`. Looma never reads, indexes, or syncs them.
- Obsidian plugins, Canvas files, and Dataview queries. Looma shows Dataview blocks as code.

## Where Looma keeps its own data

Looma stores its state in `.looma/` in the vault.

| Path | Contents |
|---|---|
| `.looma/trash/` | Deleted notes. Restore them from **Trash**. |
| `.looma/conflicts/` | Backups made before you overwrite a changed file. |
| `.looma/operations/` | A log that finishes an interrupted rename or move. |
| `.looma/skills/` | Your custom Ask skills. |

Add `.looma/` to the excluded folders in Obsidian if you do not want to see it there.

## Avoid edit conflicts

If a file changes on disk while you edit it in Looma, Looma does not overwrite it. It saves your text as `<name> (conflicted copy yyyy-MM-dd HHmmss).md` next to the original. Merge the two files, then delete the copy.
