# Looma Edge Showcase (v0.5.0 Defense Edition)

A Google-Edge-inspired, scroll-driven **project defense showcase** for **Looma v0.5.0**, built with **Vite**, **Vanilla TypeScript**, **16 modular CSS stylesheets**, and **Native Canvas 2D**.

## Highlights for Defense Presentations

- **3 Real Device Recordings** (transcoded from `recordings/` to fast-loading `540×1188` H.264 MP4s with crisp poster frames, chapter jump pills, and `1× / 1.5× / 2×` playback speed):
  - `01-vault-arch.mp4`: Architecture overview, outline navigation, Safe Writes, and Backlinks
  - `02-semantic-weave.mp4`: Keyword 0 hits → cross-lingual EmbeddingGemma 2 → RaTeX → Weave insertion
  - `03-adk-agent.mp4`: Google ADK 2.2.0 agent, custom skills, Room history, 19 tool calls (`LOOMA-DEFENSE-050`), and model switching
  - *(Raw recording `04` accidentally captured the phone launcher and is omitted; R2 sync preview and dark-mode views are presented via verified v0.5.0 screenshots.)*
- **All 17 Updated v0.5.0 Screenshots** in `public/assets/screenshots/`.
- **#agent — Google ADK 2.2.0 Agent & Gemma 4**: 3-phone fan, interactive `defense-brief` 19-tool-call trace replay, on-device LiteRT-LM / cloud API security cards, and local model & skills views.
- **#weave — SyncPlanner Simulator, Weave Graph & Safe Writes**: Interactive 3-way scenario simulator (`First sync`, `Remote delete → trash`, `Concurrent conflict`), 3D sample-vault constellation, and 4 stacked deep-dive cards.
- **#evolution — Verified Engineering Hub**: 6 source-verified KPI tiles (`251` Kotlin files, `398` active passing tests, `0` Lint errors, `2` Gradle gates, `37.93 MiB` Release APK, `2` Gradle modules), interactive architecture layer/boundary inspector, `v0.3.0 → v0.4.0 → v0.5.0` evolution table, and real bug-fix case studies (`1e4724b`, `0506731`).
- **Bilingual (`中文` default / `EN` toggle)** aligned with updated project docs, plus a right-edge chapter quick-jump rail for live defense Q&A.

## Run Locally & Test

```bash
npm --prefix website/edge-showcase test
npm --prefix website/edge-showcase run build
npm --prefix website/edge-showcase run dev
```
