# Looma Showcase Website

A `labs.google`-inspired multi-page showcase for **Looma** (`v0.4.0`), built with **Angular 21**, **TypeScript**, **Matter.js**, and modern CSS (`@property` Houdini transitions, `linear()` spring curves, SVG shape masks, progressive backdrop-blur header, curved orbital carousel, and category-morphing palettes).

## Pages & Features

- **Home (`/`)**: Masked `100dvh` featured hero carousel (`demo.mp4` + device previews), curved orbital capabilities carousel with 5 category morphing pills (`All`, `Vault & Editor`, `On-Device AI`, `Weave & Links`, `M3 Expressive`), spring-lift graduation showcase cards, and interactive `matter-js` falling physics shapes above the footer.
- **Playground (`/playground`)**: Keyword vs. on-device EmbeddingGemma 2 semantic search simulator using real notes from `docs/sample-vault/`, editable Markdown + live Reading Mode preview with interactive checklists & `[[wiki links]]`, Weave suggestions preview, and Light/Dark Android screenshots.
- **Architecture (`/architecture`)**: Interactive module boundary explorer (`navigation/` → `feature/*` → `core/*`), Safe Writes breakdown (`VaultWriteCoordinator`, SHA-256 `NoteRevision`, `VaultRelocation`), and FAQ accordion.
- **Releases (`/releases`)**: `v0.4.0` highlights, JDK 25 / Android SDK 37 build commands with copy button, core tech stack, and full changelog timeline.
- **Bilingual**: English (default) & 简体中文 instant toggle (`EN / 中文`) in the header and footer.

## Run Locally

```bash
cd website/labs-showcase
npm start
```

Open `http://localhost:4200/` in your browser.

Or serve the pre-built static output directly (works from any subdirectory thanks to relative `./` base href and hash routing):

```bash
python3 -m http.server 4200 --directory website/labs-showcase/dist/looma-website/browser
```

## Production Build & Tests

```bash
cd website/labs-showcase
npm run build
npm test -- --watch=false
```

Production static output is generated in `website/labs-showcase/dist/looma-website/browser/`.
