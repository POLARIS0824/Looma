import { escapeHtml } from '../core/runtime';
import {
  AGENT_STAGE,
  ARCH_STAGE,
  BiText,
  CHROME_COPY,
  CRAFT_COPY,
  EXPLORE_COPY,
  FAQ_COPY,
  FOOTER_COPY,
  GEMMA_COPY,
  GET_COPY,
  GITHUB_URL,
  HERO_COPY,
  HIGHLIGHTS_COPY,
  HOW_COPY,
  Lang,
  PRIVACY_COPY,
  RELEASES_URL,
  SHOT_GROUPS,
  SHOWCASE_COPY,
  SYNC_STAGE,
  VIDEO_REELS,
} from '../data/content';
import { renderSymbolsSprite } from './symbols';

const t = (text: BiText, lang: Lang): string => escapeHtml(text[lang]);
const nlText = (text: BiText, lang: Lang): string => escapeHtml(text[lang]).replaceAll('\n', '<br />');

function iconUse(id: string): string {
  return `<svg aria-hidden="true"><use href="#${id}"/></svg>`;
}

function renderShowcaseSlideContent(slide: (typeof SHOWCASE_COPY.slides)[number], lang: Lang): string {
  if (slide.kind === 'arch') {
    const branchY = [32, 103, 175, 246];
    return `
      <div class="stage-win stage-win--arch">
        <div class="mind-canvas">
          <svg class="mind-svg" viewBox="0 0 702 278" preserveAspectRatio="none" aria-hidden="true">
            ${ARCH_STAGE.nodes
              .map((n, i) => {
                const y = branchY[i];
                const d = `M 142 139 C 176 139, 178 ${y}, 212 ${y}`;
                return `
                  <path class="mind-line" data-arch-path="${n.id}" d="${d}" />
                  <path class="mind-line-out" data-arch-path="${n.id}" d="M 482 ${y} C 516 ${y}, 518 139, 552 139" />`;
              })
              .join('')}
          </svg>

          <div class="mind-root">
            <strong>${escapeHtml(ARCH_STAGE.rootTitle)}</strong>
            <span>${t(ARCH_STAGE.rootSub, lang)}</span>
          </div>

          <div class="mind-layers" role="group" aria-label="${lang === 'zh' ? '架构分层' : 'Architecture layers'}">
            ${ARCH_STAGE.nodes
              .map(
                (n, i) => `
              <button class="mind-node ${i === 1 ? 'is-active' : ''}" type="button" data-arch-node="${n.id}" aria-pressed="${i === 1 ? 'true' : 'false'}">
                <strong>${t(n.label, lang)}</strong>
                <span>${t(n.meta, lang)}</span>
              </button>`,
              )
              .join('')}
          </div>

          <div class="mind-leaves" id="archLeaves" aria-live="polite"></div>
        </div>
        <div class="stage-win__foot">
          <span id="archGateNote" aria-live="polite"></span>
        </div>
      </div>`;
  }

  if (slide.kind === 'agent') {
    return `
      <div class="stage-win stage-win--agent">
        <div class="win-bar">
          <span class="win-prompt">${escapeHtml(AGENT_STAGE.prompt)}</span>
          <div class="win-actions">
            <div class="win-seg" role="group" aria-label="${lang === 'zh' ? '运行后端' : 'Model runtime'}">
              <button class="is-active" type="button" data-agent-mode="local" aria-pressed="true">${t(AGENT_STAGE.modeLocal, lang)}</button>
              <button type="button" data-agent-mode="cloud" aria-pressed="false">${t(AGENT_STAGE.modeCloud, lang)}</button>
            </div>
            <button class="win-ico-btn" id="agentPlayBtn" type="button" aria-pressed="true">${lang === 'zh' ? '暂停' : 'Pause'}</button>
            <button class="win-ico-btn" id="agentResetBtn" type="button" aria-label="${lang === 'zh' ? '重置轨迹' : 'Reset trace'}">${iconUse('i-refresh')}</button>
          </div>
        </div>

        <div class="agent-rows">
          ${AGENT_STAGE.steps
            .map(
              (st, idx) => `
            <button class="agent-row agent-row--${st.tone} ${idx === 0 ? 'is-active' : ''}" type="button" data-agent-step="${idx}">
              <span class="agent-row__num">${escapeHtml(st.num)}</span>
              <code class="agent-row__tool">${escapeHtml(st.tool)}</code>
              <span class="agent-row__text">${t(st.text, lang)}</span>
            </button>`,
            )
            .join('')}
        </div>

        <div class="stage-win__foot">
          <span id="agentModeDesc" aria-live="polite">${t(AGENT_STAGE.modeDesc.local, lang)}</span>
        </div>
      </div>`;
  }

  if (slide.kind === 'sync') {
    const first = SYNC_STAGE.scenarios[0];
    return `
      <div class="stage-win stage-win--sync" id="syncStage" data-mode="first">
        <div class="win-bar">
          <div class="win-seg" role="tablist" aria-label="${lang === 'zh' ? '同步场景' : 'Sync scenarios'}">
            ${SYNC_STAGE.scenarios
              .map(
                (sc, i) =>
                  `<button class="${i === 0 ? 'is-active' : ''}" type="button" role="tab" aria-selected="${i === 0 ? 'true' : 'false'}" data-sync-tab="${sc.id}">${t(sc.tab, lang)}</button>`,
              )
              .join('')}
          </div>
          <span class="win-sub">Safe Writes · Remotely Save</span>
        </div>

        <div class="sync-lane">
          <div class="sync-end">
            <span class="sync-end__ico">${iconUse('i-file')}</span>
            <strong id="syncLocalLbl">${t(first.localLabel, lang)}</strong>
            <small>VaultWriteCoordinator · SHA-256</small>
          </div>

          <svg class="sync-svg" viewBox="0 0 220 64" aria-hidden="true">
            <path class="sync-track" d="M 8 32 H 212" />
            <path class="sync-pulse" d="M 8 32 H 212" />
            <circle r="4" fill="#3186ff">
              <animateMotion dur="2.2s" repeatCount="indefinite" path="M 8 32 H 212" />
            </circle>
            <circle r="3.5" fill="#19b94e">
              <animateMotion dur="2.6s" repeatCount="indefinite" begin="-1.1s" path="M 212 32 H 8" />
            </circle>
          </svg>

          <div class="sync-hub">
            <strong id="syncPlannerLbl">${t(first.plannerLabel, lang)}</strong>
            <small>looma_sync.db</small>
          </div>

          <svg class="sync-svg" viewBox="0 0 220 64" aria-hidden="true">
            <path class="sync-track" d="M 8 32 H 212" />
            <path class="sync-pulse" d="M 8 32 H 212" />
            <circle r="4" fill="#3186ff">
              <animateMotion dur="2.2s" repeatCount="indefinite" begin="-0.5s" path="M 8 32 H 212" />
            </circle>
          </svg>

          <div class="sync-end">
            <span class="sync-end__ico">${iconUse('i-sync')}</span>
            <strong id="syncRemoteLbl">${t(first.remoteLabel, lang)}</strong>
            <small>Accept-Encoding: identity · W/ strip</small>
          </div>
        </div>

        <div class="stage-win__foot">
          <span id="syncSummary" aria-live="polite">${t(first.summary, lang)}</span>
        </div>
      </div>`;
  }

  if (slide.kind === 'morph') {
    return `
      <div class="polish" id="polish">
        <div class="polish__head">
          <div class="seg" role="tablist" aria-label="${lang === 'zh' ? 'Markdown 视图模式' : 'Markdown mode'}">
            <button id="tabRaw" role="tab" type="button" data-mode="raw" aria-selected="true" aria-controls="polishPanel">${t(CRAFT_COPY.tabRaw, lang)}</button>
            <button id="tabPolished" role="tab" type="button" data-mode="polished" aria-selected="false" aria-controls="polishPanel">${t(CRAFT_COPY.tabPolished, lang)}</button>
            <span class="seg__thumb" aria-hidden="true"></span>
          </div>
          <span class="polish__chip">${t(CRAFT_COPY.chip, lang)}</span>
        </div>
        <div class="polish__card" id="polishPanel" role="tabpanel" aria-labelledby="tabRaw">
          <div class="polish__bar">
            <span class="polish__status"><i></i><span id="polishLabel">${t(CRAFT_COPY.labelRaw, lang)}</span></span>
          </div>
          <p class="polish__text" id="polishText" aria-live="polite"></p>
          <div class="polish__math-row" aria-label="${lang === 'zh' ? 'RaTeX 分式公式渲染示例' : 'Rendered RaTeX equation sample'}">
            <span class="math-label">RaTeX</span>
            <span class="math-eq">
              <span class="math-fn">cos</span>(<i>θ</i>) =
              <span class="math-frac">
                <span class="math-num"><b>q</b> · <b>p</b></span>
                <span class="math-den">&#8214;<b>q</b>&#8214; · &#8214;<b>p</b>&#8214;</span>
              </span>
            </span>
          </div>
          <div class="polish__meta">
            <span><b id="mFill">0</b> ${t(CRAFT_COPY.metaSyntax, lang)}</span>
            <span><b id="mVocab">0</b> ${t(CRAFT_COPY.metaLinks, lang)}</span>
            <span><b id="mWords">0</b> ${t(CRAFT_COPY.metaChars, lang)}</span>
          </div>
        </div>
      </div>`;
  }

  if (slide.kind === 'video') {
    const firstReel = VIDEO_REELS[0];
    return `
      <div class="stage-video" id="gVideo">
        <div class="stage-video__phone">
          <video width="540" height="1188" muted loop playsinline preload="metadata" poster="${firstReel.poster}">
            <source src="${firstReel.src}" type="video/mp4" />
          </video>
          <button class="stage-video__btn" id="gVideoBtn" type="button" aria-label="${lang === 'zh' ? '播放视频' : 'Play video'}">
            <span class="ico-play"></span>
          </button>
        </div>
        <div class="stage-video__meta">
          <div class="stage-reels" role="tablist" aria-label="${lang === 'zh' ? '选择实机录屏' : 'Select device recording'}">
            ${VIDEO_REELS.map(
              (r, i) =>
                `<button class="g-reel-btn ${i === 0 ? 'is-active' : ''}" type="button" role="tab" aria-selected="${i === 0 ? 'true' : 'false'}" data-reel="${r.id}">${t(r.tab, lang)}</button>`,
            ).join('')}
          </div>
          <span class="stage-kicker" id="gVideoBadge">${t(firstReel.badge, lang)}</span>
          <h3 id="gVideoTitle">${t(firstReel.title, lang)}</h3>
          <div class="stage-video__controls">
            <div class="stage-chapters" id="gVideoChapters"></div>
            <button class="g-speed-btn" id="gVideoSpeed" type="button" aria-label="${lang === 'zh' ? '切换倍速' : 'Playback speed'}">1×</button>
          </div>
        </div>
      </div>`;
  }

  return `
    <div class="stage-shots-wrap">
      <div class="win-seg stage-shots-tabs" role="tablist" aria-label="${lang === 'zh' ? '截图分类' : 'Screenshot groups'}">
        ${SHOT_GROUPS.map(
          (g, i) =>
            `<button class="${i === 0 ? 'is-active' : ''}" type="button" role="tab" aria-selected="${i === 0 ? 'true' : 'false'}" data-shot-group="${g.id}">${t(g.tab, lang)}</button>`,
        ).join('')}
      </div>
      <div class="stage-shots" id="shotsTrioHost"></div>
    </div>`;
}

export function renderAppMarkup(lang: Lang): string {
  const sourceY = [52, 123, 194, 265, 336];
  const hubY = 194;

  return `
${renderSymbolsSprite()}

<div class="loader" aria-hidden="true">
  <div class="loader__inner">
    <div class="loader__brand">
      <img src="assets/logo.svg" alt="" width="40" height="40" />
      <span class="loader__threads"><i></i><i></i><i></i><i></i></span>
    </div>
    <div class="loader__line">
      <span id="loaderStatusText">${t(CHROME_COPY.loaderText, lang)}</span>
      <span class="loader__pct"><b id="loaderPct">0</b>%</span>
    </div>
    <div class="loader__bar"><i id="loaderBar"></i></div>
  </div>
</div>

<a class="skip-link" href="#main">${lang === 'zh' ? '跳到主要内容' : 'Skip to main content'}</a>

<header class="nav" id="nav">
  <div class="nav__inner">
    <a href="#top" class="nav__brand" aria-label="${lang === 'zh' ? 'Looma 首页' : 'Looma home'}">
      <img class="nav__mark" src="assets/logo.svg" alt="" width="26" height="26" />
      <span>${t(CHROME_COPY.brand, lang)}</span>
      <span class="nav__ver">${CHROME_COPY.versionTag}</span>
    </a>

    <div class="nav__right">
      <nav class="nav__links" aria-label="${lang === 'zh' ? '页面导航' : 'Sections'}">
        ${CHROME_COPY.nav
          .map((n) => `<a href="${n.href}" data-nav="${n.id}">${t(n.label, lang)}</a>`)
          .join('')}
      </nav>

      <div class="nav__utils">
        <a class="nav__icon-link" href="${GITHUB_URL}" target="_blank" rel="noopener" aria-label="GitHub">
          ${iconUse('i-github')}
        </a>
        <button class="lang-toggle" id="langToggle" type="button" aria-label="${lang === 'zh' ? '切换语言' : 'Switch language'}">
          <span class="${lang === 'en' ? 'is-selected' : ''}">EN</span>
          <span aria-hidden="true">/</span>
          <span class="${lang === 'zh' ? 'is-selected' : ''}">中文</span>
        </button>
        <a href="#get" class="nav__cta">${t(CHROME_COPY.cta, lang)}</a>
      </div>

      <button class="nav__menu-btn" id="navMenuBtn" type="button" aria-expanded="false" aria-controls="mobileDrawer" aria-label="${lang === 'zh' ? '菜单' : 'Menu'}">
        ${iconUse('i-menu')}
      </button>
    </div>
  </div>
</header>

<nav class="mobile-drawer" id="mobileDrawer" aria-label="${lang === 'zh' ? '移动端导航' : 'Mobile navigation'}">
  ${CHROME_COPY.nav.map((n) => `<a href="${n.href}" data-nav="${n.id}">${t(n.label, lang)}</a>`).join('')}
  <a href="#get">${t(CHROME_COPY.cta, lang)}</a>
</nav>

<main id="main">
  <!-- ===================================================================
       1. INSET ROUNDED HERO CARD — "Weave your thoughts."
       =================================================================== -->
  <section class="hero-wrap" id="top" data-bg="#ffffff" data-theme="light">
    <div class="hero-card" id="heroCard">
      <div class="hero-card__content">
        <p class="hero-eyebrow">${t(HERO_COPY.eyebrow, lang)}</p>

        <div class="hero-headlines" id="heroSlides" aria-live="polite">
          ${HERO_COPY.slides
            .map(
              (s, i) => `
            <div class="hero-slide ${i === 0 ? 'is-active' : ''}" data-hero-slide="${i}" aria-hidden="${i === 0 ? 'false' : 'true'}">
              ${i === 0 ? '<h1 class="hero-title">' : '<p class="hero-title" aria-hidden="true">'}
                <span class="hero-title__prefix">${t(s.prefix, lang)}</span>
                <span class="hero-title__hl ${s.blueGradient ? 'hero-title__hl--gn' : ''}">${t(s.highlight, lang)}</span>
              ${i === 0 ? '</h1>' : '</p>'}
              <p class="hero-sub">${t(s.sub, lang)}</p>
            </div>`,
            )
            .join('')}
        </div>

        <div class="hero-actions">
          <a href="#showcase" class="btn-primary">
            <span>${t(HERO_COPY.cta, lang)}</span>
          </a>
          <div class="hero-dots" role="tablist" aria-label="${lang === 'zh' ? '首页主题切换' : 'Hero highlights'}">
            ${HERO_COPY.slides
              .map(
                (s, i) =>
                  `<button class="hero-dot ${i === 0 ? 'is-active' : ''}" type="button" role="tab" aria-selected="${i === 0 ? 'true' : 'false'}" aria-label="${t(s.highlight, lang)}" data-hero-dot="${i}"></button>`,
              )
              .join('')}
          </div>
        </div>
      </div>

      <div class="hero-deck" id="heroDeck" aria-hidden="true">
        ${HERO_COPY.cards
          .map(
            (card, i) => `
          <div class="hero-float hero-float--${i}">
            <img src="${card.src}" alt="" width="540" height="1188" decoding="async" draggable="false" />
          </div>`,
          )
          .join('')}
      </div>
    </div>
  </section>

  <!-- ===================================================================
       2. HOW IT WORKS — Split Left Copy / Right-Bleed Animated Node Flow
       =================================================================== -->
  <section class="how" id="how" data-bg="#ffffff" data-theme="light">
    <div class="how__grid">
      <div class="how__copy reveal">
        <h2 class="section-title">${nlText(HOW_COPY.title, lang)}</h2>
        <p class="section-body">${t(HOW_COPY.body, lang)}</p>
      </div>

      <div class="how__visual reveal" aria-hidden="true">
        <div class="flow-stage">
          <svg class="flow-svg" viewBox="0 0 690 390" preserveAspectRatio="xMidYMid meet">
            ${HOW_COPY.sources
              .map((_, i) => {
                const y = sourceY[i];
                const d = `M 204 ${y} C 246 ${y}, 256 ${hubY}, 296 ${hubY}`;
                return `
                  <path class="flow-track" d="${d}" />
                  <circle r="3.2" fill="#3186ff" class="flow-dot">
                    <animateMotion dur="${(3.0 + i * 0.25).toFixed(2)}s" repeatCount="indefinite" begin="${(-i * 0.55).toFixed(2)}s" path="${d}" />
                  </circle>`;
              })
              .join('')}
            <path class="flow-track" d="M 480 194 L 640 194" />
            <circle r="3.2" fill="#3186ff">
              <animateMotion dur="2.2s" repeatCount="indefinite" path="M 480 194 L 640 194" />
            </circle>
          </svg>

          <div class="flow-sources">
            ${HOW_COPY.sources
              .map(
                (src) => `
              <div class="flow-chip">
                <span class="flow-chip__ico">${iconUse(src.icon)}</span>
                <div class="flow-chip__text">
                  <b>${t(src.label, lang)}</b>
                  <span>${t(src.sub, lang)}</span>
                </div>
              </div>`,
              )
              .join('')}
          </div>

          <div class="flow-hub">
            <div class="flow-hub__halo"></div>
            <div class="flow-hub__card">
              <img src="assets/logo.svg" alt="" width="38" height="38" />
              <div class="flow-hub__meta">
                <b>${t(HOW_COPY.hubTitle, lang)}</b>
                <span>${t(HOW_COPY.hubSub, lang)}</span>
              </div>
            </div>
          </div>
        </div>
      </div>
    </div>
  </section>

  <!-- ===================================================================
       3. WIDE EDGE-PEEKING ANIMATED SHOWCASE CAROUSEL
       =================================================================== -->
  <section class="showcase" id="showcase" data-bg="#ffffff" data-theme="light">
    <div class="showcase__viewport" id="showcaseViewport">
      <div class="showcase__track" id="showcaseTrack">
        ${SHOWCASE_COPY.slides
          .map(
            (slide, i) => `
          <article class="stage-slide ${i === 0 ? 'is-active' : ''}" data-slide="${i}" id="slide-${slide.id}" aria-hidden="${i === 0 ? 'false' : 'true'}">
            <div class="stage-card">
              <div class="stage-aura" aria-hidden="true"></div>
              ${renderShowcaseSlideContent(slide, lang)}
            </div>
          </article>`,
          )
          .join('')}
      </div>
      <button class="stage-nav stage-nav--prev" id="showcasePrev" type="button" aria-label="${lang === 'zh' ? '上一张' : 'Previous slide'}">
        ${iconUse('i-chevron-l')}
      </button>
      <button class="stage-nav stage-nav--next" id="showcaseNext" type="button" aria-label="${lang === 'zh' ? '下一张' : 'Next slide'}">
        ${iconUse('i-chevron-r')}
      </button>
    </div>

    <div class="wrap showcase__caption">
      <div class="showcase__info" aria-live="polite">
        <h2 id="showcaseTitle">${t(SHOWCASE_COPY.slides[0].title, lang)}</h2>
        <p id="showcaseDesc">${t(SHOWCASE_COPY.slides[0].desc, lang)}</p>
      </div>
      <div class="showcase__dots" role="tablist" aria-label="${lang === 'zh' ? '演示幻灯片' : 'Showcase slides'}">
        ${SHOWCASE_COPY.slides
          .map(
            (s, i) =>
              `<button class="showcase-dot ${i === 0 ? 'is-active' : ''}" type="button" role="tab" aria-selected="${i === 0 ? 'true' : 'false'}" aria-label="${t(s.title, lang)}" data-showcase-dot="${i}"></button>`,
          )
          .join('')}
      </div>
    </div>
  </section>

  <!-- ===================================================================
       4. EXPLORE PILLARS — 2×2 Grid Over Single Diffused Blue Aura
       =================================================================== -->
  <section class="explore" id="explore" data-bg="#ffffff" data-theme="light">
    <div class="wrap explore__grid">
      <div class="explore__copy reveal">
        <h2 class="section-title">${nlText(EXPLORE_COPY.title, lang)}</h2>
        <p class="section-body">${t(EXPLORE_COPY.sub, lang)}</p>
      </div>

      <div class="explore__stage">
        <div class="explore__aura" aria-hidden="true"></div>
        <div class="explore__cards">
          ${EXPLORE_COPY.cards
            .map(
              (card) => `
            <a class="ecard reveal" href="${card.href}" ${typeof card.slideIndex === 'number' ? `data-jump-slide="${card.slideIndex}"` : ''}>
              <span class="ecard__ico">${iconUse(card.icon)}</span>
              <h3>${t(card.title, lang)}</h3>
              <p class="ecard__desc">${t(card.desc, lang)}</p>
              <div class="ecard__foot">
                <span>${t(card.meta, lang)}</span>
                <span class="ecard__arrow" aria-hidden="true">${iconUse('i-arrow-ur')}</span>
              </div>
            </a>`,
            )
            .join('')}
        </div>
      </div>
    </div>
  </section>

  <!-- ===================================================================
       5. SINE-WAVE ENGINEERING MILESTONES (#highlights)
       =================================================================== -->
  <section class="quotes reveal" id="highlights" data-bg="#ffffff" data-theme="light">
    <svg class="quotes__wave" viewBox="0 0 1440 240" preserveAspectRatio="none" aria-hidden="true">
      <path class="qwave qwave--a" d="M0,120 C160,20 320,220 480,120 C640,20 800,220 960,120 C1120,20 1280,220 1440,120" />
      <path class="qwave qwave--b" d="M0,136 C180,230 340,30 520,128 C700,226 860,28 1040,128 C1220,228 1340,48 1440,120" />
    </svg>
    <div class="quotes__mask" aria-hidden="true"></div>
    <div class="wrap quotes__inner">
      <blockquote class="quotes__text" id="hlQuote" aria-live="polite"></blockquote>
      <a class="quotes__source" id="hlSource" href="#get"></a>
      <div class="quotes__dots" role="tablist" aria-label="${lang === 'zh' ? '工程里程碑' : 'Engineering highlights'}">
        ${HIGHLIGHTS_COPY.map(
          (h, i) =>
            `<button class="quote-dot ${i === 0 ? 'is-active' : ''}" type="button" role="tab" aria-selected="${i === 0 ? 'true' : 'false'}" aria-label="${t(h.source, lang)}" data-hl-dot="${i}"></button>`,
        ).join('')}
      </div>
    </div>
  </section>

  <!-- ===================================================================
       6. EMBEDDINGGEMMA 2 (#gemma — Preserved Dark 3D Visual Peak)
       =================================================================== -->
  <section class="gemma" id="gemma" data-bg="#06070a" data-theme="dark">
    <div class="gemma__pin" id="gemmaPin">
      <div class="gemma__sticky">
        <canvas id="embCanvas" aria-hidden="true"></canvas>
        <div class="gemma__copy">
          <span class="gemma__logo"><i></i><span>${t(GEMMA_COPY.badge, lang)}</span></span>
          <h2 class="gemma__title">
            <span class="gt gt--a">${t(GEMMA_COPY.titleA, lang)}</span>
            <span class="gt gt--b">${t(GEMMA_COPY.titleB, lang)}</span>
          </h2>
          <p class="gemma__desc">${GEMMA_COPY.desc[lang]}</p>
          <div class="legend">
            ${GEMMA_COPY.legend.map((l) => `<span><i class="lg ${l.cls}"></i>${t(l.label, lang)}</span>`).join('')}
          </div>
          <p class="gemma__note">${t(GEMMA_COPY.note, lang)}</p>
        </div>
      </div>
    </div>

    <div class="wrap">
      <div class="gemma-probe reveal" id="gemmaProbe">
        <div class="gemma-probe__head">
          <h3>${t(GEMMA_COPY.probeTitle, lang)}</h3>
          <div class="probe-pills">
            ${GEMMA_COPY.probes
              .map(
                (p, idx) =>
                  `<button class="probe-pill ${idx === 0 ? 'is-active' : ''}" type="button" data-probe="${p.id}" aria-pressed="${idx === 0 ? 'true' : 'false'}">“${escapeHtml(p.query)}”</button>`,
              )
              .join('')}
          </div>
        </div>
        <div class="probe-grid">
          <div class="probe-col">
            <h4>${t(GEMMA_COPY.keywordCol, lang)}</h4>
            <div id="probeKeywordBox" aria-live="polite"></div>
          </div>
          <div class="probe-col probe-col--sem">
            <h4>${t(GEMMA_COPY.semanticCol, lang)}</h4>
            <div id="probeSemanticBox" aria-live="polite"></div>
          </div>
        </div>
        <p class="probe-explanation" id="probeExplanation" aria-live="polite"></p>
      </div>
    </div>

    <div class="wrap gemma__cols">
      ${GEMMA_COPY.cards
        .map(
          (card) => `
        <article class="gm-card reveal">
          <span class="gm-kicker">${t(card.kicker, lang)}</span>
          <h3>${t(card.title, lang)}</h3>
          <p>${t(card.body, lang)}</p>
        </article>`,
        )
        .join('')}
    </div>
  </section>

  <!-- ===================================================================
       7. PRIVACY & TRUST — Full-Bleed #f3f7fb Concentric Orbit
       =================================================================== -->
  <section class="privacy" id="privacy" data-bg="#f3f7fb" data-theme="light">
    <div class="wrap privacy__inner reveal">
      <h2 class="privacy__title">${nlText(PRIVACY_COPY.title, lang)}</h2>
      <p class="privacy__sub">
        ${t(PRIVACY_COPY.sub, lang)}
        <a href="${GITHUB_URL}" target="_blank" rel="noopener">${t(PRIVACY_COPY.link, lang)}</a>
      </p>

      <div class="privacy__orbit" aria-hidden="true">
        <span class="p-ring p-ring--1"></span>
        <span class="p-ring p-ring--2"></span>
        <span class="p-ring p-ring--3"></span>
        <div class="p-lock">
          ${iconUse('i-lock')}
        </div>
        ${PRIVACY_COPY.chips
          .map(
            (c, i) =>
              `<div class="p-node p-node--${i}" title="${t(c.label, lang)}">${iconUse(c.icon)}</div>`,
          )
          .join('')}
      </div>
    </div>
  </section>

  <!-- ===================================================================
       8. HAIRLINE FAQ ACCORDION (Exclusive native <details name="looma-faq">)
       =================================================================== -->
  <section class="faq" id="faq" data-bg="#ffffff" data-theme="light">
    <div class="wrap faq__wrap">
      <div class="faq__head">
        <h2 class="section-title">${t(FAQ_COPY.title, lang)}</h2>
        <p>${t(FAQ_COPY.sub, lang)}</p>
      </div>

      <div class="faq__list">
        ${FAQ_COPY.items
          .map(
            (it) => `
          <details class="faq__item" name="looma-faq">
            <summary>
              <span>${t(it.q, lang)}</span>
              ${iconUse('i-chevron')}
            </summary>
            <div class="faq__a"><p>${it.a[lang]}</p></div>
          </details>`,
          )
          .join('')}
      </div>
    </div>
  </section>

  <!-- ===================================================================
       9. COMPACT GET & BUILD STRIP
       =================================================================== -->
  <section class="get" id="get" data-bg="#ffffff" data-theme="light">
    <div class="wrap">
      <div class="get-card reveal">
        <div class="get-card__top">
          <div class="get-card__info">
            <div class="get-card__brand">
              <img src="assets/logo.svg" alt="" width="32" height="32" />
              <h2>${t(GET_COPY.title, lang)}</h2>
            </div>
            <p>${t(GET_COPY.specs, lang)}</p>
          </div>
          <div class="get-card__actions">
            <a class="btn-primary" href="${RELEASES_URL}" target="_blank" rel="noopener">
              ${iconUse('i-android')}
              <span>${t(GET_COPY.btnPrimary, lang)}</span>
            </a>
            <a class="btn-text" href="${GITHUB_URL}" target="_blank" rel="noopener">
              <span>${t(GET_COPY.btnSecondary, lang)}</span>
              ${iconUse('i-arrow-ur')}
            </a>
          </div>
        </div>
        <div class="build-bar">
          <code>${escapeHtml(GET_COPY.buildCommand)}</code>
          <button class="build-copy" id="copyBuildBtn" type="button">
            ${iconUse('i-copy')}
            <span>${t(GET_COPY.copyLabel, lang)}</span>
          </button>
        </div>
      </div>
    </div>
  </section>
</main>

<div class="horizon-wash" aria-hidden="true"></div>

<footer class="foot" data-bg="#ffffff" data-theme="light">
  <div class="wrap foot__bar">
    <div class="foot__left">
      <img src="assets/logo.svg" alt="" width="20" height="20" />
      <span>${t(FOOTER_COPY.brandNote, lang)}</span>
    </div>
    <nav class="foot__links" aria-label="${lang === 'zh' ? '页脚链接' : 'Footer links'}">
      ${FOOTER_COPY.links
        .map(
          (l) =>
            `<a href="${l.href}" ${l.external ? 'target="_blank" rel="noopener"' : ''}>${t(l.label, lang)}</a>`,
        )
        .join('')}
    </nav>
  </div>
</footer>

<div class="lightbox" id="mediaLightbox" role="dialog" aria-modal="true" aria-hidden="true" aria-labelledby="lightboxCaption">
  <div class="lightbox__panel">
    <button class="lightbox__close" id="lightboxClose" type="button" aria-label="${lang === 'zh' ? '关闭预览' : 'Close preview'}">
      ${iconUse('i-close')}
    </button>
    <img id="lightboxImg" alt="" />
    <p id="lightboxCaption"></p>
  </div>
</div>
`;
}
