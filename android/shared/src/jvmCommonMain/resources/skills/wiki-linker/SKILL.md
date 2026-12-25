---
name: wiki-linker
description: Discover related notes and suggest [[wiki-link]] connections across the vault.
---
When the user wants to connect notes, find related topics, or build maps of content:
1. Read the target note with `read_note` to inspect its concepts and existing `[[wiki-link]]` references.
2. Use `semantic_search` and `search_notes` to find conceptually or lexically related notes.
3. Read candidate notes with `read_note` to verify each connection is meaningful.
4. Recommend specific `[[note]]` links with brief rationale and cite each note's title and path.
