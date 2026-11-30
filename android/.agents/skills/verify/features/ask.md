# Ask this vault

Users chat with an agent about the connected vault. The agent searches and reads notes through tools, streams its answer, and the answer can be saved as a note. The model comes from the model sheet: the Firebase `Hybrid model` (strategies `Auto`, `On device`, `Cloud`), an enabled API model, or a downloaded or imported on-device LiteRT-LM model. Conversations are stored per vault and can be reopened.

## Sub-features

- `ask-entry`: Home root `Open navigation` opens the navigation rail (modal on compact windows). Its items are `Notes`, `Ask this vault`, `Trash` and `Settings`; `Ask this vault` opens `AskScreen` (`LoomaRoute.Ask`). The top bar title is `Ask this vault` until the first message, then the first question. Top bar actions: `Back`, `Skills`, `Chat history`, and `New chat` once the chat has messages.
- `ask-empty`: with no messages the page shows `What do you want to find in your notes?` and `Chat with your notes in <vault>`. When no model is usable and the keyboard is hidden it also shows `Add a model in Manage models to start chatting with your vault.` with a `Manage models` button.
- `ask-composer`: the field placeholder is `Ask your notes` (over 1,000 characters: `Use a question of 1,000 characters or fewer`). The send button has description `Send` (`Stop` while a turn runs). The model chip appears only while the composer is expanded (focused, non-empty or sheet open): with a model chosen it is a split button whose trailing part has description `Choose model`; with no model it is a button with text `Choose model`.
- `ask-model-sheet`: title `Model`, close description `Cancel`. A wheel lists models with a source tag (`Hybrid`, `On device`, `API`); the centered row shows an effort meter (`Off`/`Low`/`Medium`/`High`, opens `Thinking effort`) when the model has more than one effort. Strategy toggles `Auto`, `On device`, `Cloud` appear only when the model offers more than one strategy; without AICore (Gemini Nano unavailable) the Firebase model offers only `Cloud`, so no toggles show. `Download model` appears when Nano is downloadable. `Manage models` opens Settings → `Models` ([settings.md](settings.md)). With no models: `No models yet. Add one in Manage models.`
- `ask-turn`: sending adds the user bubble and a streaming assistant message with optional `Thinking process`, a tool-call card (`<N> tool calls`; items such as `Searching keywords`, `Reading note`, `Find relevant notes`), the Markdown answer and an origin line (`Generated in cloud`, `Generated on device` or `Generated from local model`, optionally ` · <reason>` such as `needs vault tools`). Finished answers have `Save as note` (then `Open saved note`) and, on the last message, `Retry`. Errors show a banner with `Retry`, e.g. `App verification failed. Update the app and try again.` or `You are offline. Connect to the internet or switch to an on-device model.`
- `ask-issues`: sending without a model shows `Choose or add a model first.` with `Manage models`; a saved choice that is unavailable on this device (for example a stored `On device` strategy without AICore) shows `This model is not available on this device. Pick a cloud, API, or downloaded model.` with `Choose model`, which opens Settings → `Models`.
- `ask-history-skills`: `Chat history` sheet lists saved conversations (`No saved conversations yet` when empty; row action `Delete conversation`); tapping one reloads it. `Skills` sheet lists built-in skills (`vault-briefing`, `note-organizer`, `wiki-linker`, overline `Built-in`) and vault skills from `.looma/skills/*/SKILL.md` (`Custom`), each with a switch.
- `ask-save`: `Save as note` opens a dialog `Save as note` with field `File name` (prefilled from the question) and buttons `Save as note` / `Cancel`.

## How to get to it (user POV)

- Connected Home root → `Open navigation` → `Ask this vault`.

## Driving it with control.py

Preconditions: connected Home root, English UI, doctor passes. On `looma36` the build includes `app/google-services.json`, so the `Hybrid model` (Firebase) is always listed and selected; there is no AICore, so it is cloud-only.

- **Entry and sheets.** `v tap --desc 'Open navigation'`; `v tap --text 'Ask this vault'`; `v assert --text 'What do you want to find in your notes?'`. `v tap --desc 'Chat history'`; `v assert --text 'No saved conversations yet'`; `v tap --desc Cancel`. `v tap --desc Skills`; `v assert --text vault-briefing`; `v tap --desc Cancel`.
- **Model sheet.** `v tap --class android.widget.EditText`; `v text 'Persistence'`; `v tap --desc 'Choose model'`; `v assert --text Model`; `v assert --text 'Hybrid model'`; `v assert --text Auto --absent`; `v tap --desc Cancel`.
- **Send.** `v tap --desc Send`; `v assert --desc 'New chat'`. Without a registered App Check debug token the turn ends with `App verification failed. Update the app and try again.` and `Retry`. With the token registered (see [SKILL.md](../SKILL.md) Launch) and network, expect tool cards (`Searching keywords`, and `Searching your notes…` marked `Failed` until the embedding model is downloaded), the answer and `Generated in cloud`. The cloud model can return `This model is currently experiencing high demand…`; wait and `Retry`.
- **Streaming API agent (no key needed).** Start an OpenAI-compatible SSE stub on the host, such as `app/build/verify/mock/mock_openai.py` from an earlier run, and log its requests. On `Pixel_10`, apps cannot reach `10.0.2.2` (netsim Wi-Fi), so run `adb -s <serial> reverse tcp:8765 tcp:8765` and use Base URL `http://localhost:8765/v1`. On `looma36`, `http://10.0.2.2:8765/v1` works. Add the connection in Settings → `API models`, then sample `v ui` during a turn to prove partial text, and read the request log to prove tool results, history and the final no-tool request at the step limit.
- **Local model.** After a Gemma 4 E2B download on `Pixel_10`, pick it in the model sheet (`On device` tag, `Runs on this device and works offline`). The first turn spends about four minutes compiling WebGPU kernels and then answers with `Generated from local model`. Later turns take about a minute.
- **History and reset.** `v tap --desc 'Chat history'`; `v assert --text Persistence`; `v assert --desc 'Delete conversation'`; `v tap --desc Cancel`. `v tap --desc 'New chat'`; `v assert --text 'What do you want to find in your notes?'`.
- **Manage models.** `v tap --class android.widget.EditText`; `v tap --desc 'Choose model'`; `v tap --text 'Manage models'`; `v assert --text 'Choose the model for answers'`. Continue in [settings.md](settings.md), or `v key KEYCODE_BACK` back to Ask.

## Gotchas

- The `Choose model` chip and `Send` hide behind the collapsed composer: focus the field first.
- `Send` is disabled until the field is non-blank.
- The no-model hint and `Manage models` on the empty page hide while the keyboard is visible.
- `Auto` and `On device` answers need Gemini Nano through AICore on a supported physical device; neither `looma36` nor `Pixel_10` has the AICore package. Report them as `verified-unreachable` on emulators. Local LiteRT answers need `Pixel_10` (4 GB); `looma36` stops responding while loading the model.
- `AskScreen` does not persist across vault changes (`clazzContentKey = "ask/<vaultId>"`).
