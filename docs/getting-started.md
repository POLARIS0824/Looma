English · [简体中文](getting-started.zh-CN.md)

# Getting started with Looma

In this tutorial, you connect a vault, write a linked note, and find it by meaning. The walkthrough takes about ten minutes. You need an Android 9.0 or later phone and about 200 MB of free space.

## Install Looma

1. Download the APK from the [latest release](https://github.com/POLARIS0824/Looma/releases), or [build it from source](../README.md#build-from-source).
2. Open the APK on your phone and allow the install.

Looma opens on the **Choose a Looma vault** screen.

<img src="assets/screenshots/vault-gate.png" width="240" alt="Choose a Looma vault screen with a Choose folder button">

## Connect a vault

A vault is a folder of Markdown files. You can start with an empty folder, an Obsidian vault, or the [sample vault](sample-vault) in this repository.

1. Tap **Choose folder**.
2. On the system screen, turn on **Allow access to manage all files**, then go back.
3. Open `Documents`, select your folder, and tap **Use this folder**. Then tap **Allow**.
4. Confirm that the card shows **Pending**, then tap **Connect**.

Home opens and lists the notes and folders in your vault. Looma reads files in place. It does not copy or import them.

<img src="assets/screenshots/home.png" width="240" alt="Home with symmetrical folders and note cards">

## Write a note

1. Tap **+**, then tap **New note**.
2. Type `Coffee ideas` as the file name, then press Enter.
3. Type this text in the body:

	```markdown
	Try a cold brew this weekend. See [[冷萃咖啡]].

	- [ ] Buy coarse ground coffee
	#recipe
	```

4. Tap the eye icon to switch to Read mode.

The `[[冷萃咖啡]]` text becomes a link, and the task becomes a checkbox. Looma saves the file 2 seconds after you stop typing. You can find `Coffee ideas.md` inside your vault folder.

## Follow a link and see the backlink

1. In Read mode, tap **[[冷萃咖啡]]**.
2. Scroll to the end of the **冷萃咖啡** note.

The **Backlinks** panel lists `Coffee ideas`. If you rename `冷萃咖啡` later, Looma rewrites the link in `Coffee ideas.md` for you.

## Search by keyword

1. Go back to Home and tap the search bar.
2. Type `coffee`.

Every note that contains "coffee" appears with the match highlighted.

## Search by meaning and try Weave

Semantic search finds notes that share an idea even when the words or languages differ. It uses the EmbeddingGemma 2 model (about 165 MB), which runs on your phone's CPU.

1. Open **Settings** > **Semantic search**.
2. Tap **Download model**, then tap **Build index**.
3. Wait until the card shows **Index up to date**.

	<img src="assets/screenshots/semantic-setup.png" width="240" alt="Semantic search setup screen with a Download model button">

4. Go back to Home, search for `drink to make at home`, and turn on **Semantic search**.

Keyword search finds nothing for that query. Semantic search puts **Cold brew coffee** first.

| Keyword search | Semantic search |
|:---:|:---:|
| <img src="assets/screenshots/keyword-search.png" width="240" alt="Keyword search showing no matching notes for drink to make at home"> | <img src="assets/screenshots/semantic-search.png" width="240" alt="Semantic search results showing Cold brew coffee first in the English demo vault"> |

5. Open `研究/端侧语义检索架构.md` in the sample vault and tap the sparkle icon (**Weave connections**) in the top bar.

Weave suggests unlinked related notes with matching passages. Tap **Insert link** on any card to add a `[[wiki link]]`.

<img src="assets/screenshots/weave.png" width="240" alt="Weave connections sheet suggesting unlinked related notes">

## Next steps

- [Ask your notes with Agent](guides/agent.md) to set up Gemma 4 on device or connect a cloud model provider.
- [Sync with R2 or S3](guides/sync.md) to set up two-way vault sync or the S3 image bed.
- [Share the vault with Obsidian](guides/obsidian.md).
- Read the [FAQ](faq.md) for permissions, privacy, and file limits.
