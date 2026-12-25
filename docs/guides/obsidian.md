English · [简体中文](obsidian.zh-CN.md)

# Use Looma with Obsidian

Looma and Obsidian read the same folder of Markdown files. This guide shows how to share one vault between Obsidian on a computer and Looma on Android.

## Pick a way to move files

Looma edits files on your phone. Pick one method to keep those files in sync with your computer.

- **Built-in R2 or S3 sync.** Use **Settings** > **Vault sync** in Looma with the **Remotely Save** plugin in Obsidian. See [Sync with R2 or S3](sync.md).
- **A file sync app.** Syncthing or a similar app keeps a phone folder and a computer folder in sync.
- **Git.** Termux or a Git client commits and pulls the folder on the phone.

## Connect the vault on the phone

1. Put the vault in a folder under `Documents` on the phone's internal storage. Looma cannot use the storage root, an SD card, or a cloud provider folder.
2. In Looma, open **Settings** > **Change vault**, tap **Change**, and select the folder.
3. Tap **Connect**.

Looma indexes the folder without modifying your files.

## What works the same

| Feature | Syntax | In Looma |
|---|---|---|
| Wiki link | `[[Note]]`, `[[Note\|alias]]`, `[[Note#Heading]]` | Tap to open the note. Renaming updates links. |
| Embedded image | `![[photo.png]]`, `![[photo.png\|300]]` | Rendered at the given width. |
| Markdown link | `[text](Folder/Note.md)` | Tap to open. |
| Tag | `#project`, `#project/android` | Shown on cards and searchable. |
| Frontmatter | `---` YAML block at the top | Hidden in Read mode. |
| Math | `$x^2$`, `$$...$$` | Rendered with LaTeX. Currency such as `$5` stays text. |
| Task | `- [ ]`, `- [x]` | Tap the checkbox to toggle it. |
| Table, code block, quote | GitHub Flavored Markdown | Rendered. |

## What Looma ignores

- Folders whose names start with `.`, such as `.obsidian/` and `.trash/`. Looma does not read or index them as notes.
- Obsidian plugins, Canvas files, and Dataview queries. Looma renders Dataview blocks as plain code blocks.

## Where Looma keeps its own data

Looma stores its internal state in `.looma/` inside the vault.

| Path | Contents |
|---|---|
| `.looma/trash/` | Deleted notes. Restore them from **Trash**. |
| `.looma/skills/` | Optional custom Agent skills (`<skill-name>/SKILL.md`). |
| `.looma/conflicts/` | Backups saved before you overwrite a changed file. |
| `.looma/operations/` | A journal that finishes an interrupted rename or move. |
| `.looma/abandoned-operations/` | Journals from interrupted moves that you chose to abandon. |
| `.looma/sync-tmp/` | Temporary staging files created during R2 or S3 vault sync. |

Add `.looma/` to Obsidian's excluded files list if you do not want to see it in Obsidian.

## Avoid edit conflicts

If a file changes on disk while you edit it in Looma, Looma does not overwrite the external change. It saves your version as `<name> (conflicted copy yyyy-MM-dd HHmmss).md` next to the original. Merge the two files, then delete the copy.
