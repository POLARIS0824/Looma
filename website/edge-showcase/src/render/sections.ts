import { escapeHtml } from '../core/runtime';
import {
  BiText,
  CHROME_COPY,
  CRAFT_COPY,
  EXPLORE_COPY,
  FAQ_COPY,
  FOOTER_COPY,
  GALLERY_COPY,
  GEMMA_COPY,
  GET_COPY,
  GITHUB_URL,
  HERO_COPY,
  HOW_COPY,
  Lang,
  PRIVACY_COPY,
  RELEASES_URL,
  SHOWCASE_COPY,
} from '../data/content';
import { renderSymbolsSprite } from './symbols';

const t = (text: BiText, lang: Lang): string => escapeHtml(text[lang]);
const nlText = (text: BiText, lang: Lang): string => escapeHtml(text[lang]).replaceAll('\n', '<br />');

function iconUse(id: string): string {
  return `<svg aria-hidden="true"><use href="#${id}"/></svg>`;
}

function renderShowcaseSlideContent(slide: (typeof SHOWCASE_COPY.slides)[number], lang: Lang): string {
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
              <span class="math-fn">sim</span>(<i>q</i>, <i>p</i>) =
              <span class="math-frac">
                <span class="math-num"><i>q</i> · <i>p</i></span>
                <span class="math-den">&#8214;<i>q</i>&#8214; · &#8214;<i>p</i>&#8214;</span>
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
    return `
      <div class="stage-video" id="gVideo">
        <div class="stage-video__phone">
          <video width="720" height="1584" muted loop playsinline preload="metadata" poster="assets/screenshots/home.png">
            <source src="assets/demo.mp4" type="video/mp4" />
          </video>
          <button class="stage-video__btn" id="gVideoBtn" type="button" aria-label="${lang === 'zh' ? '播放视频' : 'Play video'}">
            <span class="ico-play"></span>
          </button>
        </div>
        <div class="stage-video__meta">
          <span class="stage-kicker">${lang === 'zh' ? 'Looma v0.4.0 · Android 真机实录' : 'Looma v0.4.0 · Android Screen Capture'}</span>
          <h3>${lang === 'zh' ? '点击章节直接跳转演示片段' : 'Jump straight to any workflow chapter'}</h3>
          <div class="stage-chapters">
            ${GALLERY_COPY.chapters
              .map(
                (ch, i) =>
                  `<button class="g-chapter-btn ${i === 0 ? 'is-active' : ''}" type="button" data-time="${ch.time}">${t(ch.label, lang)}</button>`,
              )
              .join('')}
          </div>
        </div>
      </div>`;
  }

  return `
    <div class="stage-shots">
      ${(slide.shots ?? [])
        .map(
          (shot) => `
        <figure class="stage-shot">
          <div class="stage-shot__frame">
            <img src="${shot.src}" alt="${t(shot.alt, lang)}" width="1080" height="2424" decoding="async" draggable="false" />
          </div>
          <figcaption>${t(shot.label, lang)}</figcaption>
        </figure>`,
        )
        .join('')}
    </div>`;
}

export function renderAppMarkup(lang: Lang): string {
  // Flow source vertical positions matching the right-hand SVG threads (690x390 viewBox)
  const sourceY = [52, 123, 194, 265, 336];
  const hubX = 366;
  const hubY = 194;

  return `
${renderSymbolsSprite()}

<div class="loader" aria-hidden="true">
  <div class="loader__inner">
    <div class="loader__brand">
      <img src="assets/logo.svg" alt="" width="44" height="44" />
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
      <img class="nav__mark" src="assets/logo.svg" alt="" width="28" height="28" />
      <span>${t(CHROME_COPY.brand, lang)}</span>
      <span class="nav__tag">${CHROME_COPY.versionTag}</span>
    </a>

    <div class="nav__right">
      <nav class="nav__links" aria-label="${lang === 'zh' ? '页面导航' : 'Sections'}">
        ${CHROME_COPY.nav
          .map((n) => `<a href="${n.href}" data-nav="${n.id}">${t(n.label, lang)}</a>`)
          .join('')}
      </nav>

      <button class="lang-toggle" id="langToggle" type="button" aria-label="${lang === 'zh' ? '切换语言' : 'Switch language'}">
        <span class="${lang === 'en' ? 'is-selected' : ''}">EN</span>
        <span class="${lang === 'zh' ? 'is-selected' : ''}">中文</span>
      </button>

      <a href="#get" class="nav__cta">${t(CHROME_COPY.cta, lang)}</a>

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
       1. INSET ROUNDED HERO CARD
       =================================================================== -->
  <section class="hero-wrap" id="top" data-bg="#ffffff" data-theme="light">
    <div class="hero-card" id="heroCard">
      <div class="hero-card__glow hero-card__glow--a" aria-hidden="true"></div>
      <div class="hero-card__glow hero-card__glow--b" aria-hidden="true"></div>

      <div class="hero-card__content">
        <div class="hero-headlines" id="heroSlides" aria-live="polite">
          ${HERO_COPY.slides
            .map(
              (s, i) => `
            <div class="hero-slide ${i === 0 ? 'is-active' : ''}" data-hero-slide="${i}" style="--hero-accent:${s.accent}" aria-hidden="${i === 0 ? 'false' : 'true'}">
              ${i === 0 ? '<h1 class="hero-title">' : '<p class="hero-title" aria-hidden="true">'}
                <span class="hero-title__prefix">${t(s.prefix, lang)}</span>
                <span class="hero-title__hl">${t(s.highlight, lang)}</span>
              ${i === 0 ? '</h1>' : '</p>'}
              <p class="hero-sub">${t(s.sub, lang)}</p>
            </div>`,
            )
            .join('')}
        </div>

        <div class="hero-actions">
          <a href="#get" class="btn-primary">
            ${iconUse('i-android')}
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
          <span class="hero-note">${t(HERO_COPY.secondaryNote, lang)}</span>
        </div>
      </div>

      <div class="hero-deck" id="heroDeck" aria-hidden="true">
        ${HERO_COPY.cards
          .map(
            (card, i) => `
          <div class="hero-float hero-float--${i}">
            <img src="${card.src}" alt="" width="1080" height="2424" decoding="async" draggable="false" />
          </div>`,
          )
          .join('')}
      </div>
    </div>
  </section>

  <!-- ===================================================================
       2. HOW IT WORKS — Split Left Copy / Right-Bleed Woven Node Flow
       =================================================================== -->
  <section class="how" id="how" data-bg="#ffffff" data-theme="light">
    <div class="how__grid">
      <div class="how__copy reveal">
        <span class="section-kicker">${t(HOW_COPY.kicker, lang)}</span>
        <h2 class="section-title">${nlText(HOW_COPY.title, lang)}</h2>
        <p class="section-body">${t(HOW_COPY.body, lang)}</p>
      </div>

      <div class="how__visual reveal" aria-hidden="true">
        <div class="flow-stage">
          <svg class="flow-svg" viewBox="0 0 690 390" preserveAspectRatio="xMidYMid meet">
            ${HOW_COPY.sources
              .map((src, i) => {
                const y = sourceY[i];
                const d = `M 196 ${y} C 236 ${y}, 244 ${hubY}, ${hubX - 92} ${hubY}`;
                return `
                  <path class="flow-track" d="${d}" />
                  <path class="flow-pulse" d="${d}" stroke="${src.color}" style="--delay:${(-i * 0.55).toFixed(2)}s" />
                  <circle r="3.5" fill="${src.color}" class="flow-dot">
                    <animateMotion dur="${(3.2 + i * 0.32).toFixed(2)}s" repeatCount="indefinite" begin="${(-i * 0.6).toFixed(2)}s" path="${d}" />
                  </circle>`;
              })
              .join('')}
            <!-- Output branches -->
            <path class="flow-track" d="M 458 194 C 492 194, 496 116, 528 116" />
            <path class="flow-track" d="M 458 194 L 528 194" />
            <path class="flow-track" d="M 458 194 C 492 194, 496 272, 528 272" />
            <circle r="3.2" fill="#258bfd"><animateMotion dur="2.8s" repeatCount="indefinite" path="M 458 194 C 492 194, 496 116, 528 116" /></circle>
            <circle r="3.2" fill="#19b94e"><animateMotion dur="2.4s" repeatCount="indefinite" begin="-0.8s" path="M 458 194 L 528 194" /></circle>
            <circle r="3.2" fill="#fa4438"><animateMotion dur="3.0s" repeatCount="indefinite" begin="-1.4s" path="M 458 194 C 492 194, 496 272, 528 272" /></circle>
          </svg>

          <div class="flow-sources">
            ${HOW_COPY.sources
              .map(
                (src) => `
              <div class="flow-chip" style="--c:${src.color}">
                <span class="flow-chip__ico">${iconUse(src.icon)}</span>
                <span class="flow-chip__label">${t(src.label, lang)}</span>
                <span class="flow-chip__tag">${t(src.tag, lang)}</span>
              </div>`,
              )
              .join('')}
          </div>

          <div class="flow-hub">
            <div class="flow-hub__halo"></div>
            <div class="flow-hub__card">
              <img src="assets/logo.svg" alt="" width="44" height="44" />
              <div class="flow-hub__meta">
                <b>${t(HOW_COPY.hubTitle, lang)}</b>
                <span>${t(HOW_COPY.hubSub, lang)}</span>
              </div>
            </div>
          </div>

          <div class="flow-outputs">
            ${HOW_COPY.outputs
              .map((out, i) => `<div class="flow-out flow-out--${i}">${t(out, lang)}</div>`)
              .join('')}
          </div>
        </div>
      </div>
    </div>
  </section>

  <!-- ===================================================================
       3. INTERACTIVE SHOWCASE CAROUSEL (Wide Stage + Peeking Neighbors)
       =================================================================== -->
  <section class="showcase" id="showcase" data-bg="#ffffff" data-theme="light">
    <div class="showcase__viewport" id="showcaseViewport">
      <div class="showcase__track" id="showcaseTrack">
        ${SHOWCASE_COPY.slides
          .map(
            (slide, i) => `
          <article class="stage-slide ${i === 0 ? 'is-active' : ''}" data-slide="${i}" id="slide-${slide.id}" aria-hidden="${i === 0 ? 'false' : 'true'}">
            <div class="stage-card">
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

    <p class="wrap showcase__footnote">${t(SHOWCASE_COPY.note, lang)}</p>
  </section>

  <!-- ===================================================================
       4. EXPLORE CORE CAPABILITIES — Asymmetric 2×2 Offset Grid
       =================================================================== -->
  <section class="explore" id="explore" data-bg="#ffffff" data-theme="light">
    <div class="wrap explore__grid">
      <div class="explore__copy reveal">
        <h2 class="section-title">${nlText(EXPLORE_COPY.title, lang)}</h2>
        <p class="section-body">${t(EXPLORE_COPY.sub, lang)}</p>
      </div>

      <div class="explore__cards">
        ${EXPLORE_COPY.cards
          .map(
            (card, i) => `
          <a class="ecard ecard--${i} reveal" href="${card.href}" ${typeof card.slideIndex === 'number' ? `data-jump-slide="${card.slideIndex}"` : ''} style="--ec:${card.accent};--eg:${card.glow}">
            <div class="ecard__top">
              <span class="ecard__ico">${iconUse(card.icon)}</span>
              <span class="ecard__arrow" aria-hidden="true">${iconUse('i-arrow-ur')}</span>
            </div>
            <h3>${t(card.title, lang)}</h3>
            <p class="ecard__desc">${t(card.desc, lang)}</p>
            <span class="ecard__meta">${t(card.meta, lang)}</span>
          </a>`,
          )
          .join('')}
      </div>
    </div>
  </section>

  <!-- ===================================================================
       5. EMBEDDINGGEMMA 2 (#gemma — Single Dark Visual Peak, PRESERVED)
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
       6. PRIVACY & TRUST — Full-Bleed Soft Mist Band
       =================================================================== -->
  <section class="privacy" id="privacy" data-bg="#f2f6fc" data-theme="light">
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
              `<div class="p-chip p-chip--${i}">${iconUse(c.icon)}<span>${t(c.label, lang)}</span></div>`,
          )
          .join('')}
      </div>
    </div>
  </section>

  <!-- ===================================================================
       7. HAIRLINE FAQ + COMPACT GET STRIP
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
          <details class="faq__item">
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

  <section class="get" id="get" data-bg="#ffffff" data-theme="light">
    <div class="wrap">
      <div class="get-card reveal">
        <div class="get-card__top">
          <div class="get-card__info">
            <div class="get-card__brand">
              <img src="assets/logo.svg" alt="" width="34" height="34" />
              <h2>${t(GET_COPY.title, lang)}</h2>
            </div>
            <p>${t(GET_COPY.specs, lang)}</p>
          </div>
          <div class="get-card__actions">
            <a class="btn-primary" href="${RELEASES_URL}" target="_blank" rel="noopener">
              ${iconUse('i-android')}
              <span>${t(GET_COPY.btnPrimary, lang)}</span>
            </a>
            <a class="btn-outline" href="${GITHUB_URL}" target="_blank" rel="noopener">
              ${iconUse('i-github')}
              <span>${t(GET_COPY.btnSecondary, lang)}</span>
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
      <img src="assets/logo.svg" alt="" width="22" height="22" />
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
`;
}
