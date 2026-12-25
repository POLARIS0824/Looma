English · [简体中文](agent.zh-CN.md)

# Ask your notes with Agent

**Agent** answers questions about the open vault. It runs a Google ADK 2.2.0 agent backed by either an on-device LiteRT-LM model or a cloud API provider you configure. It streams each reply, keeps per-vault chat history, and lets you save an answer as a note.

## Set up an on-device model

On-device models run offline after download and keep your notes on the phone.

1. Open **Settings** > **Models & providers**.
2. Under **On-device models**, tap the download icon next to **Gemma 4 E2B** (about 2.6 GB, requires at least 6 GB of RAM) or **Gemma 4 E4B** (about 3.7 GB, requires at least 8 GB of RAM). Looma downloads the file in the background and verifies its SHA-256 hash.
3. To use your own `.litertlm` file instead, tap **Import .litertlm** and pick the file. Looma validates the file with LiteRT-LM before saving it.
4. Tap a downloaded or imported model to select it as the active model.

Looma runs on-device generation on the GPU first and falls back to the CPU if the GPU backend fails. The fallback choice is saved per model file so later sessions start on the working backend. On devices flagged as low-RAM or with less than 6 GB of RAM, semantic search pauses while an on-device model is answering and the agent falls back to keyword search.

| Model list | Models & providers overview |
|:---:|:---:|
| <img src="../assets/screenshots/local-models.png" width="240" alt="On-device LiteRT-LM model list with Gemma 4 E2B, Gemma 4 E4B, and imported model"> | <img src="../assets/screenshots/models.png" width="240" alt="Models screen header with ready imported model, import button, and Add provider action"> |

## Add a cloud model provider

1. Open **Settings** > **Models & providers**, then tap **Add provider**.
2. Enter a **Name** and choose a **Provider**. Each preset sets the API type and fills in the default **Base URL**. To set the **API type** yourself, choose **Custom**.
3. Enter the **Base URL** and **API key**. Use an `https://` base URL without an endpoint path such as `/chat/completions`.
4. Tap **Fetch list** to load model IDs from the provider, then turn on the models you want in the model sheet. To add a model manually, enter its ID in **Add model ID** and tap **Add model**.
5. Tap **Save**.
6. To verify the connection, reopen the saved provider and tap **Test**. **Last check: connected** confirms the base URL and API key work.

Looma encrypts API keys with AES-256-GCM in the Android Keystore and keeps them on this device. When you ask a question with a cloud model, Looma sends your prompt, related note excerpts, and tool results to the selected provider.

## Ask a question

1. Open **Agent** from the navigation menu.
2. In the message bar, tap **Choose model** or the current model name, then pick an on-device or cloud model.
3. If the model supports thinking (including Gemma 4 catalog models and supported cloud models), open **Thinking effort** and choose **Off**, **Low**, **Medium**, or **High**. Higher effort gives the model a larger thinking budget before it answers (512, 1,024, or 2,048 tokens on device). For imported `.litertlm` files, thinking options appear when LiteRT-LM reports thinking support in the file metadata.
4. Enter a question of up to 1,000 characters, then tap **Send**. Tool calls and thinking blocks appear as the agent runs. To cancel the run, tap **Stop**.
5. To keep an answer as a note, tap **Save as note**, enter a **File name**, and tap **Save**. Tap **Open saved note** to open it.

| Agent response | Skills |
|:---:|:---:|
| <img src="../assets/screenshots/agent.png" width="240" alt="Agent reply showing tool call summary and note citations"> | <img src="../assets/screenshots/skills.png" width="240" alt="Skills sheet listing built-in and vault skills"> |

## Chat history, memory, and skills

- **Chat history.** Looma saves conversations per vault in local Room storage. Tap the history icon in the top bar to switch to an earlier chat or delete one, or tap **New chat** to start fresh. Switching vaults loads only that vault's sessions.
- **Context compaction.** Long conversations summarize automatically with a sliding window so multi-turn chats stay within the model's context limit.
- **Cross-session memory.** Completed turns are indexed locally in AndroidX AppSearch per vault. The agent can call `load_memory` when you refer to earlier conversations.
- **Skills.** Open the overflow menu in the top bar and tap **Skills** to enable or disable workflow guides. Looma ships three built-in skills (`vault-briefing`, `note-organizer`, and `wiki-linker`) and loads custom `SKILL.md` folders from `.looma/skills/` inside your vault.

## Write a custom skill

1. In your vault, create a folder under `.looma/skills/`, such as `.looma/skills/meeting-notes/`.
2. Create `SKILL.md` saved as UTF-8 without a BOM:

	```markdown
	---
	name: meeting-notes
	description: Turn rough meeting notes into decisions and action items.
	---
	When the user asks to summarize a meeting note:
	1. Find and read the note with `search_notes` and `read_note`.
	2. List the decisions first, then the action items with owners.
	```

3. Open **Agent**, tap the overflow menu, and tap **Skills**. Confirm that `meeting-notes` appears under **Vault**.

Both `name` and `description` are required in YAML frontmatter. Do not save `SKILL.md` with a UTF-8 BOM, because the frontmatter parser expects `---` at the first byte.

## Tools

The agent only reads and searches the vault. It has no write tool. To add an answer to the vault, tap **Save as note**.

| Tool | Purpose |
|---|---|
| `search_notes` | Finds notes by keyword in titles, tags, and body text. |
| `read_note` | Reads one note by its relative path. |
| `semantic_search` | Finds passages by meaning. Requires the semantic search model and index. |
| `load_memory` | Recalls details from earlier conversations in the current vault. |
| `list_skills`, `load_skill`, `load_skill_resource` | Discovers and loads enabled built-in or vault skills on demand. |
