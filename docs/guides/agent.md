# Ask your notes with Agent

**Agent** answers questions about the open vault. It runs a Google ADK agent with three read-only tools and streams each reply. You can save an answer as a note.

## Add a model provider

1. Open **Settings** > **Model providers**, then tap **Add provider**.
2. Enter a **Name** and choose a **Provider**. Each preset sets the API type and fills in the default **Base URL**. To set the **API type** yourself, choose **Custom**.
3. Enter the **Base URL** and **API key**. Use an `https://` base URL without an endpoint path such as `/chat/completions`.
4. Tap **Fetch list** to load model IDs from the provider, then turn on the models you want in the model sheet. To add a model manually, enter its ID in **Add model ID** and tap **Add model**.
5. Tap **Save**.
6. To verify the connection, reopen the saved provider and tap **Test**. **Last check: connected** confirms the base URL and API key work.

Looma encrypts API keys with AES-256-GCM in the Android Keystore and keeps them on this device. When you ask a question, Looma sends your prompt, related note excerpts, and tool results to the selected provider.

## Ask a question

1. Open **Agent** from the navigation menu.
2. In the message bar, tap **Choose model** or the current model name, then pick a model.
3. If the model supports thinking, open **Thinking effort** and choose **Off**, **Low**, **Medium**, or **High**. Higher effort gives the model a larger thinking budget before it answers.
4. Enter a question of up to 1,000 characters, then tap **Send**. Tool calls appear as the agent runs. To cancel the run, tap **Stop**.
5. To keep an answer as a note, tap **Save as note**, enter a **File name**, and tap **Save**. Tap **Open saved note** to open it.

To clear the conversation, tap **New chat**. Looma does not save conversations, and switching vaults clears the current chat.

## Tools

The agent only reads and searches the vault. It has no write tool. To add an answer to the vault, tap **Save as note**.

| Tool | Purpose |
|---|---|
| `search_notes` | Finds notes by keyword in titles, tags, and body text. |
| `read_note` | Reads one note by its relative path. |
| `semantic_search` | Finds passages by meaning. Requires the semantic search model and index. |
