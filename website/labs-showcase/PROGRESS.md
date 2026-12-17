# Looma Website — Development Progress

Last updated: 2026-12-17

## 1. Aligned Decisions & Scope

- **Output directory**: `website/labs-showcase/` inside the repository root (relocated from `website/` to keep the root clean alongside future site editions; isolated from `site/`, `android/`, and `windows/`).
- **Target project scope**: Introduces **Looma v0.4.0** (local-first Markdown notes for Android with on-device CPU semantic search via EmbeddingGemma 2 / LiteRT-LM, Obsidian `.md` compatibility, Weave connections, `sora-editor` + RaTeX math, optional S3 image bed, and Material 3 Expressive UI). Legacy v0.2.0–v0.3.0 features omitted in v0.4.0 (Ask agent and two-way S3/R2 vault sync) are referenced only in the release timeline.
- **Tech stack (aligned with `https://labs.google/`)**: Angular 21 (`@angular/core` ^21.2.0, `@angular/build` ^21.2.33), TypeScript (~5.9.2), `matter-js`, and modern CSS (`@property`, `linear(...)` spring overshoot curve, SVG shape masks, 5-layer progressive `backdrop-filter` blur, View Transitions).
- **Languages**: Full English and Simplified Chinese copy (`I18nService`), defaulting to English (`'en'`) with persistent `EN / 中文` switching in both header and footer.

---

## 2. Completed Implementation

### Design System & Shared Components
- **Tokens & Animations** (`src/styles/_tokens.scss`, `src/styles/_animations.scss`, `src/styles.scss`):
  - Warm stone `#F3EFEA` base surface and 5 category color palettes (`all`, `create`, `develop` dark `#202024` + `#48F08B`, `explore` amber `#FCC934`, `learn` sky blue `#5E9BFF`) with smooth `0.7s` background transitions.
  - High-contrast ink tokens (`--gl-color-ink`, `--gl-color-ink-muted`, `--gl-color-ink-subtle`, `--gl-panel-bg`, `--gl-panel-inset`, `--gl-control-border`).
- **SVG Morphing Shapes & 3D Background** (`src/app/shared/shape.component.ts`, `src/app/shared/shapes-bg.component.ts`):
  - 5 SVG geometric shapes (`hexagon`, `circle`, `square`, `clover`, `leaf`) with multi-axis `gl-float` motion and `rotateY` + blur morph transitions on category switching.
- **Liquid Pill Button** (`src/app/shared/liquid-button.component.ts`):
  - Pointer-reactive SVG pill edge bulge (`ResizeObserver` + `requestAnimationFrame`) paired with golden-ratio (`1.618`) staggered character hover roll.
- **Header & Footer** (`src/app/shared/header.component.ts`, `src/app/shared/footer.component.ts`):
  - 5-layer progressive backdrop-blur header with scroll-direction auto-hide, adaptive `surface--dark` / `surface--light` contrast, `EN / 中文` switcher, GitHub link, and mobile drawer with floating shapes.
  - Full-width footer wordmark paired with Looma's woven SVG mark and monospace project metadata strip.
- **`matter-js` Physics Arena** (`src/app/shared/falling-elements.component.ts`):
  - Intersection-triggered gravity drop of Looma and geometric SVG tokens with wall/floor collisions, drag-and-toss `MouseConstraint` interaction, and a reset button (`Drop shapes`).

### Multi-Page Routes (`src/app/app.routes.ts`)
1. **Home (`/`)** — `src/app/pages/home/`:
   - `featured-hero.component.ts`: `100dvh` dark showcase carousel with animated SVG shape mask reveals (`hero-mask-reveal`), `demo.mp4` + `demo.gif` poster on slide 1, dual Android screenshot stage, and auto-advancing capsule progress indicators.
   - `orbital-carousel.component.ts`: Curved orbital card carousel with drag-to-scrub, arrow controls, keyboard navigation, 5 category morphing filter pills, and card detail dialog (`card-modal`).
   - `graduation-carousel.component.ts`: Horizontal snap-scroll spotlight cards with frosted glass origin → destination pills, `@property` gradient scrim, `linear(...)` spring-lift headline, and CSS grid-row description reveal.
   - `home-page.component.ts`: Full showcase flow integrating hero, orbital carousel, graduation cards, pre-footer CTA, and `matter-js` falling shapes.
2. **Playground (`/playground`)** — `src/app/pages/playground/playground-page.component.ts`:
   - Keyword vs. on-device EmbeddingGemma 2 semantic search simulator backed by real sample vault notes from `docs/sample-vault/` (`Cold brew.md`, `Coffee chat with Mia.md`, `Embedding notes.md`, `Zettelkasten method.md`, `Welcome to Looma.md`, `读书笔记.md`).
   - Dual-mode editable Markdown & interactive Reading Mode preview (interactive task checkboxes, clickable `[[wiki links]]`, Light/Dark theme switch, Weave connection suggestions + `[[link]]` insert).
   - Real Light/Dark Android screenshot strip.
3. **Architecture (`/architecture`)** — `src/app/pages/architecture/architecture-page.component.ts`:
   - Interactive layer explorer (`navigation/` → `feature/*` → `core/*` → `Files + Indexes`), three safe-write guarantees (`VaultWriteCoordinator`, `NoteRevision` SHA-256, `VaultRelocation` journal), and FAQ accordion.
4. **Releases (`/releases`)** — `src/app/pages/releases/releases-page.component.ts`:
   - `v0.4.0` spotlight, copyable source build commands (`JDK 25`, `Android SDK Platform 37`, `./gradlew assembleDebug`, `./gradlew check`), tech stack tags, and `v0.1.0`–`v0.4.0` changelog timeline.

### Media Assets (`public/assets/`)
- Copied Looma assets from `docs/assets/`: `logo.svg`, `demo.gif`, `demo.mp4`, `social-preview.png`, and 11 active v0.4.0 screenshots in `public/assets/screenshots/`.

---

## 3. Issues Diagnosed & Fixed

1. **Offline build & CLI prompt blockers** (`angular.json`):
   - Disabled Angular analytics prompt (`"analytics": false`) and remote font inlining (`"fonts": false`) so `ng build` succeeds cleanly without network access.
   - Added `"allowedCommonJsDependencies": ["matter-js"]` and component style budget `"10kB"` / `"16kB"` to eliminate build warnings.
2. **Static subpath 404 & refresh 404** (`src/index.html`, `src/app/app.config.ts`):
   - Changed `<base href="/">` to `<base href="./">` and enabled `withHashLocation()` so serving `dist/looma-website/browser/` from any root or subdirectory works without server-side rewrite rules.
3. **Typography & surface contrast audit** (`_tokens.scss`, `styles.scss`, `header`, `orbital-carousel`, `graduation-carousel`, `playground`, `architecture`, `releases`):
   - Replaced `mix-blend-mode: difference` over colored shapes/headers with explicit light/dark foreground ink tokens (`--gl-color-ink`, `--gl-color-ink-muted`, `--gl-color-ink-subtle`) and solid panel tokens (`--gl-panel-bg`, `--gl-panel-inset`).
   - Fixed `#5E9BFF` active pill text contrast (`#0C1A33`), dark `Develop` mode carousel arrow borders (`--gl-control-border`), modal badge colors under dark mode, and light/dark `[[wiki link]]` colors in Playground.
4. **Modal z-index penetration & badge overlap** (`orbital-carousel.component.ts`, `home-page.component.ts`, reported via `website/temp/PixPin_2026-12-17_11-39-54.png`):
   - Added `isolation: isolate; z-index: 1;` to `.home-carousel__container`, removed `isolation: isolate` from `.home-flow`, and raised `.card-modal-backdrop` to `z-index: 1000` so orbital cards no longer stack above the open modal or header.
   - Moved `.carousel-card__badge` out of the screenshot top-left corner (where it overlapped the Android `9:41` status bar) into `.carousel-card__content`, and updated modal media to `object-fit: contain`.

---

## 4. Current Verification Status

| Check | Command | Latest Result |
|---|---|---|
| Production build | `npm --prefix /mnt/d/Code/Looma-agent/website/labs-showcase run build` | **Passed** (0 errors, 0 warnings; `9.249s`; output in `website/labs-showcase/dist/looma-website/browser/`) |
| Unit tests | `npm --prefix /mnt/d/Code/Looma-agent/website/labs-showcase test -- --watch=false` | **Passed** (`1 file, 4/4 tests passed` in `src/app/app.spec.ts`: root render, EN/ZH toggle, semantic vs. keyword search, orbital modal open/close) |

---

## 5. Pending / Optional Next Steps

- **Live browser visual check**: Confirm the latest build visually in browser across desktop (`1440px+`) and mobile (`375px`) viewports (specifically re-checking the orbital modal in `website/temp/` screenshot area, category switching across all 5 palettes, and `matter-js` physics drag/drop).
- **Cleanup temporary screenshot folder**: Remove `website/labs-showcase/temp/` (`PixPin_2026-12-17_11-39-54.png`) once visual verification is complete before committing.
- **Deployment setup (if needed)**: Decide whether to publish `website/labs-showcase/dist/looma-website/browser/` via GitHub Actions / GitHub Pages.

---

## 6. Local Preview Commands

Serve the built static site (works identically in WSL or Windows without `node_modules`):

```bash
python3 -m http.server 4200 --directory website/labs-showcase/dist/looma-website/browser
```

Or run the Angular dev server (in WSL where `node_modules` was installed):

```bash
cd website/labs-showcase
npm start
```

Then visit `http://localhost:4200/`.
