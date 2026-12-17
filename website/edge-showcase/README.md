# Looma Edge Showcase

A scroll-driven showcase for **Looma v0.4.0** inspired by `https://developers.google.com/edge/apps#gallery`, built with **Vite**, **Vanilla TypeScript**, **Modular CSS** (14 scoped stylesheets), and **Native Canvas 2D**.

## Structure

- `#top` (**Hero**): Particle-contained Android phone SDF canvas (`inference: on-device CPU`, `cloud vault out: 0 bytes`, `768-dim`), variable-weight letter reveal, and chapter quick chips.
- `#why` (**Why Local-First**): Scroll-lit manifesto statement and 4 animated SVG/CSS architectural pillars (`Plain .md ownership`, `Offline by nature`, `Instant 768-dim recall`, `Obsidian interoperable`).
- `#apps` (**Index**): Hairline directory rows with hover wipe transitions and pointer-following screenshot preview.
- `#gallery` (**Core Vault Gallery · `#eef2f8`**): Interactive falling/draggable woven shapes physics playground, full uncropped `demo.mp4` portrait walkthrough with chapter jumps, 3-step sticky scrollytelling showcase (`g-tile`), and 11-screen draggable skewed marquee.
- `#craft` (**Markdown Craft · `#ffffff` Aurora**): Interactive **Raw `.md` Source <-> Reading + Weave** morph demo paired with a vertical-to-horizontal pinned screenshot track.
- `#weave` (**Weave & Safe Architecture · `#00303a`**): 3D orbital constellation of real sample vault notes around Looma's mark + sticky stacking deep-dive cards (`Weave discovery`, `Safe Writes`, `Clean boundaries`).
- `#gemma` (**EmbeddingGemma 2 · `#06070a`**): 3D semantic convergence canvas + interactive Keyword vs. EmbeddingGemma 2 query comparator + runtime/storage summary cards.
- `#get`, `#faq`, & `footer`: Deliverable/build specification matrix with copyable Gradle build command, grouped native `<details>` FAQ, bilingual `EN / 中文` switcher, and cursor-illuminated giant footer wordmark.

## Run Locally

```bash
cd website/edge-showcase
npm run dev
```

Or preview the built static bundle directly from any server / subpath (both WSL `python3` and Windows `python`):

```bash
python3 -m http.server 4300 --bind 0.0.0.0 --directory website/edge-showcase/dist
```

Then open `http://localhost:4300/` (or `http://localhost:4300/#gallery`).

## Tests

```bash
npm --prefix website/edge-showcase test
```
