# Set up Ask

**Ask this vault** answers questions from your notes. This guide shows how to choose a model, use skills, and write your own skill.

## Choose a model

Open **Settings** > **Models**, then pick one option under **Default model**. **Ask** uses the default model for new chats.

| Model | Network | Setup |
|---|---|---|
| Gemma 4 E2B | None after download | Download 2.59 GB. Recommended on phones with 6 GB of RAM or more. |
| Gemma 4 E4B | None after download | Download 3.66 GB. Recommended on phones with 8 GB of RAM or more. |
| Imported LiteRT-LM file | None | Any `.litertlm` file. |
| Hybrid model | Optional | A build with `google-services.json`. See [Use the hybrid model](#use-the-hybrid-model). |
| API model | Required | Your own API key. |

### Download an on-device model

1. Open **Settings** > **Models** > **On-device models**.
2. Tap the download icon next to the model.
3. Wait for **Downloaded**. The download continues if you leave the screen, and resumes after a network drop.
4. Go back and select the model under **Default model**.

To use a model that is not in the list, tap **Import model file** and pick a `.litertlm` file. Looma runs the model on the GPU and falls back to the CPU.

### Connect an API model

1. Open **Settings** > **Models** > **API models**, then tap **Add connection**.
2. Enter a **Name**, then choose the **Provider**: OpenAI compatible, Anthropic, Gemini, or Custom.
3. Enter the **Base URL** and the **API key**.
4. Tap **Fetch list**, then choose the models that appear in **Ask**.
5. Tap **Test** and wait for **Last check: connected**.

The OpenAI-compatible provider works with servers that implement the streaming `/chat/completions` endpoint, such as OpenRouter, DeepSeek, or a local Ollama server. The Android Keystore encrypts the API key. When you ask a question, Looma sends the related note passages to that provider.

### Use the hybrid model

The hybrid model uses Gemini through Firebase AI Logic. It has three strategies.

- **Cloud** always uses Gemini in the cloud, with vault tools and the full context window.
- **On device** answers with Gemini Nano from retrieved note passages. It works offline and does not use tools. Nano needs a phone with AICore, such as a recent Pixel.
- **Auto** picks Nano or the cloud from the network state, the Nano status, the language, and the length of the question. It moves to the cloud when Nano cannot answer. It falls back to Nano when the cloud is offline or out of quota.

The reason for each route appears under the answer. **Auto** sends only English and Korean questions to Nano.

## How Ask answers

The agent reads your vault with these tools.

| Tool | What it does |
|---|---|
| `list_notes` | Lists folders, tags, and recent notes. |
| `keyword_search` | Finds notes that contain a word or phrase. |
| `search_vault` | Finds passages by meaning. Needs the semantic index. |
| `read_note` | Reads one note. Long notes are read in parts. |
| `get_note_links` | Lists the links in a note and the notes that link to it. |
| `load_skill` | Loads the full instructions of a skill. |
| `create_note` | Writes a new note, in a folder if you name one. The agent calls it only when you ask it to save something. |

The agent cannot read hidden folders such as `.looma/` and `.obsidian/`. Each answer cites the note paths it used.

## Use a skill

A skill is a set of instructions that the agent loads when a question matches it. Looma has three built-in skills.

- `vault-briefing` summarizes recent notes, themes, and open tasks.
- `note-organizer` reviews folders and tags and suggests a structure.
- `wiki-linker` finds related notes and suggests `[[links]]`.

Tap the sparkle icon on the **Ask** screen to see the skills and turn them on or off.

## Write your own skill

1. In your vault, create the folder `.looma/skills/meeting-notes/`.
2. In that folder, create `SKILL.md` with this content:

	```markdown
	---
	name: meeting-notes
	description: Turn rough meeting notes into decisions and action items.
	---
	When the user asks to clean up a meeting note:
	1. Read the note with `read_note`.
	2. List the decisions, then the action items with owners.
	3. Ask before you save the result with `create_note`.
	```

3. Open **Ask** and tap the sparkle icon. Check that `meeting-notes` appears under **Custom**.

The `name` and `description` fields are required. The agent sees only the description until it loads the skill.
