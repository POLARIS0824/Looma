---
name: vault-briefing
description: Summarize recent notes, active themes, and open tasks across the vault.
---
When the user asks for a briefing, catch-up, or overview of their vault:
1. Call `search_notes` or `semantic_search` to discover relevant or recently active notes.
2. Call `read_note` on the most relevant notes before summarizing or quoting them.
3. Search for open tasks (`- [ ]`) or action items using `search_notes` when relevant.
4. Present a concise briefing grouped by theme, citing exact note titles and paths.
