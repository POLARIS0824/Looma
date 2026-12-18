import { escapeHtml } from '../core/runtime';
import {
  BiText,
  CHROME_COPY,
  CRAFT_COPY,
  FAQ_COPY,
  FOOTER_COPY,
  GALLERY_COPY,
  GEMMA_COPY,
  GET_COPY,
  GITHUB_URL,
  HERO_COPY,
  INDEX_COPY,
  Lang,
  RELEASES_URL,
  WEAVE_COPY,
  WHY_COPY,
} from '../data/content';
import { renderSymbolsSprite } from './symbols';

const t = (text: BiText, lang: Lang): string => escapeHtml(text[lang]);

function iconUse(id: string): string {
  return `<svg aria-hidden="true"><use href="#${id}"/></svg>`;
}

function renderMatrixIcon(kind: 'gallery' | 'edit' | 'cpu' | 'obsidian'): string {
  if (kind === 'gallery') return iconUse('g-logo');
  if (kind === 'edit') return iconUse('i-code');
  if (kind === 'cpu') return iconUse('i-cpu');
  return iconUse('i-obsidian');
}

export function renderAppMarkup(lang: Lang): string {
  const nlText = (text: BiText) => escapeHtml(text[lang]).replaceAll('\n', '<br />');

  return `
${renderSymbolsSprite()}

<div class="loader" aria-hidden="true">
  <div class="loader__inner">
    <div class="loader__shapes">
      <svg><use href="#g-yellow"/></svg>
      <svg><use href="#g-red"/></svg>
      <svg><use href="#g-green"/></svg>
      <svg><use href="#g-blue"/></svg>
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
  <a href="#top" class="nav__brand" aria-label="${lang === 'zh' ? 'Looma 首页' : 'Looma home'}">
    <img class="nav__mark" src="assets/logo.svg" alt="" width="24" height="24" />
    <span>${t(CHROME_COPY.brand, lang)}</span>
    <span class="nav__tag">${CHROME_COPY.versionTag}</span>
  </a>

  <nav class="nav__links" aria-label="${lang === 'zh' ? '页面导航' : 'Sections'}">
    ${CHROME_COPY.nav
      .map(
        (n) =>
          `<a href="${n.href}" data-nav="${n.id}">${n.hasIcon ? '<svg class="nav__icon" aria-hidden="true"><use href="#g-logo"/></svg>' : ''}${t(n.label, lang)}</a>`,
      )
      .join('')}
  </nav>

  <div class="nav__actions">
    <button class="lang-toggle" id="langToggle" type="button" aria-label="${lang === 'zh' ? '切换语言' : 'Switch language'}">
      <span class="${lang === 'en' ? 'is-selected' : ''}">EN</span>
      <span class="${lang === 'zh' ? 'is-selected' : ''}">中文</span>
    </button>
    <a href="#get" class="nav__cta">
      <span>${t(CHROME_COPY.cta, lang)}</span>
      ${iconUse('i-arrow')}
    </a>
    <button class="nav__menu-btn" id="navMenuBtn" type="button" aria-expanded="false" aria-controls="mobileDrawer" aria-label="${lang === 'zh' ? '菜单' : 'Menu'}">
      ${iconUse('i-menu')}
    </button>
  </div>
</header>

<nav class="mobile-drawer" id="mobileDrawer" aria-label="${lang === 'zh' ? '移动端导航' : 'Mobile navigation'}">
  ${CHROME_COPY.nav
    .map((n) => `<a href="${n.href}" data-nav="${n.id}">${t(n.label, lang)}</a>`)
    .join('')}
  <a href="#get">${t(CHROME_COPY.cta, lang)}</a>
</nav>

<div class="cursor" aria-hidden="true"><i></i></div>

<main id="main">
  <!-- ===================================================================
       HERO
       =================================================================== -->
  <section class="hero" id="top" data-bg="#0a0b0d" data-theme="dark">
    <canvas class="hero__canvas" id="heroCanvas" aria-hidden="true"></canvas>
    <div class="hero__device" id="heroDevice" aria-hidden="true">
      <div class="readout readout--a"><span>${t(HERO_COPY.readouts.aLabel, lang)}</span><b>${t(HERO_COPY.readouts.aVal, lang)}</b></div>
      <div class="readout readout--b"><span>${t(HERO_COPY.readouts.bLabel, lang)}</span><b><em>0</em> ${t(HERO_COPY.readouts.bVal, lang)}</b></div>
      <div class="readout readout--c"><span>${t(HERO_COPY.readouts.cLabel, lang)}</span><b id="roTokens">${lang === 'zh' ? '768 维' : '768-dim'}</b></div>
      <div class="readout readout--d"><span>${t(HERO_COPY.readouts.dLabel, lang)}</span><b>${t(HERO_COPY.readouts.dVal, lang)}</b></div>
    </div>

    <div class="hero__inner">
      <div class="hero__devices">
        ${iconUse('i-android')}
        ${iconUse('i-phone')}
        ${iconUse('i-tablet')}
        <span class="hero__pill"><i></i>${t(HERO_COPY.badge, lang)}</span>
      </div>

      <h1 class="hero__title" aria-label="${escapeHtml(HERO_COPY.lines[lang].join(' '))}">
        <span class="hero__line">${escapeHtml(HERO_COPY.lines[lang][0])}</span>
        <span class="hero__line">${escapeHtml(HERO_COPY.lines[lang][1])}</span>
      </h1>

      <p class="hero__sub">${t(HERO_COPY.sub, lang)}</p>

      <div class="hero__apps">
        ${HERO_COPY.chips
          .map(
            (chip, i) => `
          <a href="${chip.href}" class="app-chip">
            <span class="app-chip__logo" style="background: rgba(255,255,255,0.08); color: ${chip.accent};">
              ${i === 0 ? '<svg aria-hidden="true" width="18" height="18"><use href="#g-logo"/></svg>' : i === 1 ? '<svg aria-hidden="true" width="16" height="16"><use href="#i-code"/></svg>' : i === 2 ? '<svg aria-hidden="true" width="16" height="16"><use href="#i-spark"/></svg>' : '<svg aria-hidden="true" width="16" height="16"><use href="#i-cpu"/></svg>'}
            </span>
            <span>${t(chip.label, lang)}</span>
          </a>`,
          )
          .join('')}
      </div>
    </div>

    <a href="#why" class="hero__scroll" aria-label="${lang === 'zh' ? '向下滚动' : 'Scroll down'}">
      <span>${t(HERO_COPY.scroll, lang)}</span>
      <i></i>
    </a>
  </section>

  <!-- ===================================================================
       WHY LOCAL-FIRST
       =================================================================== -->
  <section class="why" id="why" data-bg="#0a0b0d" data-theme="dark">
    <div class="wrap">
      <div class="kicker">${t(WHY_COPY.kicker, lang)}</div>
      <h2 class="visually-hidden">${t(WHY_COPY.kicker, lang)}</h2>
      <p class="manifesto" id="manifesto">${escapeHtml(WHY_COPY.manifesto[lang].text)}</p>

      <div class="pillars">
        <article class="pillar reveal">
          <div class="pillar__art">
            <svg viewBox="0 0 240 150" class="art-private" aria-hidden="true">
              <defs>
                <clipPath id="devClip"><rect x="80" y="12" width="80" height="126" rx="16"/></clipPath>
              </defs>
              <g class="art-grid">
                <circle cx="20" cy="30" r="1.2"/><circle cx="40" cy="70" r="1.2"/><circle cx="24" cy="118" r="1.2"/>
                <circle cx="200" cy="34" r="1.2"/><circle cx="222" cy="80" r="1.2"/><circle cx="196" cy="122" r="1.2"/>
              </g>
              <rect class="dev-wall" x="80" y="12" width="80" height="126" rx="16"/>
              <g clip-path="url(#devClip)">
                <circle r="3.4" fill="#258bfd"><animateMotion dur="5s" repeatCount="indefinite" path="M100,40 C150,30 150,90 120,100 C90,110 90,60 100,40Z"/></circle>
                <circle r="2.8" fill="#19b94e"><animateMotion dur="7s" repeatCount="indefinite" path="M140,110 C90,130 95,60 125,55 C155,50 160,100 140,110Z"/></circle>
                <circle r="2.6" fill="#fec911"><animateMotion dur="6s" repeatCount="indefinite" path="M110,120 C95,90 130,70 145,90 C160,110 125,135 110,120Z"/></circle>
                <circle r="2.4" fill="#fa4438"><animateMotion dur="4.4s" repeatCount="indefinite" path="M120,30 C140,40 145,60 125,70 C105,80 100,40 120,30Z"/></circle>
              </g>
              <circle r="3.6" fill="#fff" class="packet">
                <animate attributeName="cx" values="120;156;120" keyTimes="0;.5;1" dur="2.6s" repeatCount="indefinite" calcMode="spline" keySplines=".5 0 .9 .5;.1 .5 .5 1"/>
                <animate attributeName="cy" values="75;75;75" dur="2.6s" repeatCount="indefinite"/>
              </circle>
              <path class="ping" d="M160 55 Q170 75 160 95" fill="none">
                <animate attributeName="opacity" values="0;0;1;0;0" keyTimes="0;.45;.5;.7;1" dur="2.6s" repeatCount="indefinite"/>
              </path>
              <path class="ping ping--2" d="M167 48 Q181 75 167 102" fill="none">
                <animate attributeName="opacity" values="0;0;.6;0;0" keyTimes="0;.48;.54;.78;1" dur="2.6s" repeatCount="indefinite"/>
              </path>
            </svg>
          </div>
          <span class="pillar__num">${WHY_COPY.pillars[0].num}</span>
          <h3>${t(WHY_COPY.pillars[0].title, lang)}</h3>
          <p>${t(WHY_COPY.pillars[0].body, lang)}</p>
        </article>

        <article class="pillar reveal">
          <div class="pillar__art">
            <div class="art-offline" aria-hidden="true">
              <div class="ao-bar">
                <span class="ao-plane">
                  <svg viewBox="0 0 24 24"><path fill="currentColor" d="M10 21v-1.5l2-1.5v-5.5L3 15.5v-2l9-5.5V3.5q0-.625.438-1.062T13.5 2q.625 0 1.063.438T15 3.5V8l9 5.5v2L15 12.5V18l2 1.5V21l-3.5-1z" transform="translate(-1.5 0)"/></svg>
                </span>
                <span class="ao-label">${t(WHY_COPY.offlineLabel, lang)}</span>
                <span class="ao-toggle"><i></i></span>
              </div>
              <div class="ao-wifi">
                <svg viewBox="0 0 24 24"><path class="w3" d="M2 9a15 15 0 0 1 20 0"/><path class="w2" d="M5.5 12.5a10 10 0 0 1 13 0"/><path class="w1" d="M9 16a5 5 0 0 1 6 0"/><circle cx="12" cy="19.5" r="1.2"/></svg>
                <span class="ao-nosig">${t(WHY_COPY.offlineNoSig, lang)}</span>
              </div>
              <div class="ao-bubble ao-bubble--me">${t(WHY_COPY.offlineBubbleUser, lang)}</div>
              <div class="ao-bubble ao-bubble--ai"><span class="ao-typed">${t(WHY_COPY.offlineBubbleAi, lang)}</span></div>
            </div>
          </div>
          <span class="pillar__num">${WHY_COPY.pillars[1].num}</span>
          <h3>${t(WHY_COPY.pillars[1].title, lang)}</h3>
          <p>${t(WHY_COPY.pillars[1].body, lang)}</p>
        </article>

        <article class="pillar reveal">
          <div class="pillar__art">
            <svg viewBox="0 0 240 150" class="art-instant" aria-hidden="true">
              <path id="cloudPath" class="route" d="M58 112 C70 40 150 20 196 40"/>
              <g class="cloud" transform="translate(196 38)">
                <path d="M-18 6 a10 10 0 0 1 4-18 a13 13 0 0 1 24-2 a9 9 0 0 1 8 16 z"/>
              </g>
              <rect class="dev" x="44" y="100" width="28" height="44" rx="6"/>
              <circle class="loop" cx="58" cy="122" r="26"/>
              <circle r="3.2" class="pk-slow"><animateMotion dur="4.8s" repeatCount="indefinite" keyPoints="0;1;0" keyTimes="0;.5;1" calcMode="linear"><mpath href="#cloudPath"/></animateMotion></circle>
              <circle r="3.2" class="pk-fast"><animateMotion dur=".9s" repeatCount="indefinite" path="M58 96 a26 26 0 1 1 -0.1 0"/></circle>
              <text x="186" y="74" text-anchor="middle" class="lbl">${lang === 'zh' ? '云端往返' : 'cloud trip'}</text>
              <text x="104" y="132" class="lbl lbl--hi">${lang === 'zh' ? '端侧 CPU' : 'on-device'}</text>
            </svg>
          </div>
          <span class="pillar__num">${WHY_COPY.pillars[2].num}</span>
          <h3>${t(WHY_COPY.pillars[2].title, lang)}</h3>
          <p>${t(WHY_COPY.pillars[2].body, lang)}</p>
        </article>

        <article class="pillar reveal">
          <div class="pillar__art">
            <div class="art-personal" aria-hidden="true">
              <span class="ap-core"><img src="assets/logo.svg" alt="" width="40" height="40" /></span>
              ${WHY_COPY.orbitLabels[lang]
                .map(
                  (lbl, i) =>
                    `<span class="ap-chip" style="--a:${i * 72}deg;--d:${(-i * 1.2).toFixed(1)}s">${escapeHtml(lbl)}</span>`,
                )
                .join('')}
            </div>
          </div>
          <span class="pillar__num">${WHY_COPY.pillars[3].num}</span>
          <h3>${t(WHY_COPY.pillars[3].title, lang)}</h3>
          <p>${t(WHY_COPY.pillars[3].body, lang)}</p>
        </article>
      </div>
    </div>
  </section>

  <!-- ===================================================================
       CAPABILITIES INDEX
       =================================================================== -->
  <section class="index" id="apps" data-bg="#0a0b0d" data-theme="dark">
    <div class="wrap">
      <div class="index__head">
        <h2 class="split">${nlText(INDEX_COPY.title)}</h2>
        <p>${t(INDEX_COPY.sub, lang)}</p>
      </div>
      <ol class="index__list">
        ${INDEX_COPY.items
          .map(
            (item) => `
          <li>
            <a href="${item.target}" data-logo="${item.id}" style="--c:${item.accent}">
              <span class="ix-n">${item.num}</span>
              <span class="ix-name">${t(item.name, lang)}</span>
              <span class="ix-desc">${t(item.desc, lang)}</span>
              <span class="ix-plat">${t(item.meta, lang)}</span>
              <svg class="ix-arrow" aria-hidden="true"><use href="#i-arrow"/></svg>
            </a>
          </li>`,
          )
          .join('')}
      </ol>
    </div>
    <div class="index__float" id="indexFloat" aria-hidden="true">
      ${INDEX_COPY.items
        .map((item) => `<img data-k="${item.id}" src="${item.image}" alt="" width="1080" height="2424" />`)
        .join('')}
    </div>
  </section>

  <!-- ===================================================================
       CHAPTER 01 — LOOMA GALLERY (Ice Slate #eef2f8)
       =================================================================== -->
  <section class="ch ch--gallery" id="gallery" data-bg="#eef2f8" data-theme="light">
    <div class="g-play" id="gPlay">
      <div class="g-play__bodies" id="gBodies" aria-hidden="true"></div>
      <div class="ch__head">
        <div class="ch__tag">
          <svg class="ch__logo" aria-hidden="true"><use href="#g-logo"/></svg>
          <span>${t(GALLERY_COPY.tag, lang)}</span>
        </div>
        <h2 class="ch__title split">${t(GALLERY_COPY.title, lang)}</h2>
        <p class="ch__sub">${t(GALLERY_COPY.sub, lang)}</p>
        <div class="ctas">
          <a class="btn btn--dark" href="${RELEASES_URL}" target="_blank" rel="noopener">
            ${iconUse('i-android')}
            <span>${t(GALLERY_COPY.ctaPrimary, lang)}</span>
          </a>
          <a class="btn btn--ghost" href="${GITHUB_URL}" target="_blank" rel="noopener">
            ${iconUse('i-github')}
            <span>${t(GALLERY_COPY.ctaSecondary, lang)}</span>
          </a>
          <a class="btn btn--notify" href="#gemma">
            ${iconUse('i-cpu')}
            <span>${t(GALLERY_COPY.ctaTertiary, lang)}</span>
          </a>
        </div>
      </div>
      <div class="g-play__hint">
        <span class="hint-dot"></span>
        <span>${t(GALLERY_COPY.dragHint, lang)}</span>
      </div>
    </div>

    <div class="wrap">
      <div class="g-video reveal" id="gVideo">
        <div class="g-video__phone">
          <video width="720" height="1584" muted loop playsinline preload="metadata" poster="assets/screenshots/home.png">
            <source src="assets/demo.mp4" type="video/mp4" />
          </video>
          <button class="g-video__btn" id="gVideoBtn" type="button" aria-label="${lang === 'zh' ? '暂停视频' : 'Pause video'}">
            <span class="ico-pause"></span>
          </button>
        </div>
        <div class="g-video__meta">
          <span class="kicker kicker--dark">${lang === 'zh' ? 'Looma v0.4.0 · Android 真机实录' : 'Looma v0.4.0 · Android Screen Capture'}</span>
          <h3>${t(GALLERY_COPY.videoHeading, lang)}</h3>
          <p>${t(GALLERY_COPY.videoSub, lang)}</p>
          <div class="g-chapters">
            ${GALLERY_COPY.chapters
              .map(
                (ch, i) =>
                  `<button class="g-chapter-btn ${i === 0 ? 'is-active' : ''}" type="button" data-time="${ch.time}">${t(ch.label, lang)}</button>`,
              )
              .join('')}
          </div>
        </div>
      </div>

      <p class="g-desc words">${t(GALLERY_COPY.statement, lang)}</p>

      <div class="g-feat" id="gFeat">
        <div class="g-feat__steps">
          <div class="g-feat__intro">
            <span class="kicker kicker--dark">${t(GALLERY_COPY.featIntroKicker, lang)}</span>
            <p>${t(GALLERY_COPY.featIntroBody, lang)}</p>
          </div>
          ${GALLERY_COPY.steps
            .map(
              (st) => `
            <div class="g-step" data-step="${st.step}" role="button" tabindex="0">
              <span class="g-step__n">${st.num}</span>
              <h3>${t(st.title, lang)}</h3>
              <p>${t(st.body, lang)}</p>
            </div>`,
            )
            .join('')}
        </div>

        <div class="g-feat__visual">
          <div class="g-tile" id="gTile" data-active="0">
            <div class="g-layer g-layer--cards" data-layer="0">
              ${GALLERY_COPY.tileCards
                .map(
                  (c, idx) => `
                <div class="uc" style="--i:${idx}">
                  <span class="uc__ico" aria-hidden="true">
                    <svg class="uc__shape" aria-hidden="true"><use href="#${['g-red', 'g-green', 'g-blue', 'g-yellow'][idx]}"/></svg>
                    <svg class="uc__glyph" aria-hidden="true"><use href="#${['i-obsidian', 'i-code', 'i-cpu', 'i-spark'][idx]}"/></svg>
                  </span>
                  <small>${t(c.small, lang)}</small>
                  <b>${t(c.title, lang)}</b>
                  <em>${t(c.desc, lang)}</em>
                </div>`,
                )
                .join('')}
            </div>

            <div class="g-layer g-layer--editor" data-layer="1">
              <div class="g-math-card">
                <span class="badge">${lang === 'zh' ? 'sora-editor + RaTeX 实时预览' : 'sora-editor + RaTeX Preview'}</span>
              <pre># Embedding notes
$$ \\operatorname{sim}(q, p) = \\frac{q \\cdot p}{\\|q\\|\\,\\|p\\|} $$
- [x] $5 stays plain text
- [[Zettelkasten method]]</pre>
                <div class="g-math-formula">sim(<i>q</i>, <i>p</i>) = (<i>q</i> · <i>p</i>) / (&#8214;<i>q</i>&#8214; · &#8214;<i>p</i>&#8214;)</div>
              </div>
              <span class="g-sheen" aria-hidden="true"></span>
            </div>

            <div class="g-layer g-layer--img" data-layer="2">
              <img src="assets/screenshots/home.png" alt="${lang === 'zh' ? 'Looma 笔记库首页' : 'Looma Vault Home'}" width="1080" height="2424" decoding="async" />
              <img src="assets/screenshots/vault-gate.png" alt="${lang === 'zh' ? 'Looma 安全笔记库授权入口' : 'Looma Safe Vault Access'}" width="1080" height="2424" decoding="async" />
            </div>

            <div class="g-tile__dots"><i></i><i></i><i></i></div>
          </div>
        </div>
      </div>
    </div>

    <div class="g-comm">
      <div class="wrap g-comm__head">
        <h2 class="split">${nlText(GALLERY_COPY.marqueeTitle)}</h2>
        <p>${t(GALLERY_COPY.marqueeSub, lang)}</p>
      </div>
      <div class="marquee" id="marquee">
        <div class="marquee__track" id="marqueeTrack">
          ${[...GALLERY_COPY.shots, ...GALLERY_COPY.shots]
            .map((shot, idx) => {
              const isDup = idx >= GALLERY_COPY.shots.length;
              return `
            <div class="phone-card"${isDup ? ' aria-hidden="true"' : ''}>
              <img src="${shot.src}" alt="${isDup ? '' : t(shot.caption, lang)}" width="1080" height="2424" decoding="async" draggable="false" />
              <span class="phone-card__cap">${t(shot.caption, lang)}</span>
            </div>`;
            })
            .join('')}
        </div>
      </div>
      <p class="g-comm__signup">${t(GALLERY_COPY.marqueeNote, lang)}</p>
    </div>
  </section>

  <!-- ===================================================================
       CHAPTER 02 — MARKDOWN CRAFT & FLOW (#craft — White Aurora)
       =================================================================== -->
  <section class="ch ch--craft" id="craft" data-bg="#ffffff" data-theme="light">
    <div class="aurora" aria-hidden="true"><i></i><i></i><i></i><i></i></div>

    <div class="wrap e-head">
      <div class="ch__tag">
        <img class="ch__logo" src="assets/logo.svg" alt="" width="26" height="26" />
        <span>${t(CRAFT_COPY.tag, lang)}</span>
      </div>
      <h2 class="e-title">
        <span class="e-line">${t(CRAFT_COPY.line1, lang)}</span>
        <span class="e-line e-line--hl">${t(CRAFT_COPY.line2, lang)}</span>
      </h2>
      <div class="e-wave" id="eWave" aria-hidden="true"></div>
      <p class="ch__sub">${t(CRAFT_COPY.sub, lang)}</p>
      <div class="ctas">
        <a class="btn btn--dark" href="#weave">${iconUse('i-code')}<span>${t(CRAFT_COPY.btnPrimary, lang)}</span></a>
        <a class="btn btn--ghost" href="#gemma">${iconUse('i-spark')}<span>${t(CRAFT_COPY.btnSecondary, lang)}</span></a>
      </div>
    </div>

    <div class="wrap polish" id="polish">
      <div class="polish__head">
        <h3 class="split">${nlText(CRAFT_COPY.morphTitle)}</h3>
        <div class="seg" role="tablist" aria-label="${lang === 'zh' ? 'Markdown 视图模式' : 'Markdown mode'}">
          <button id="tabRaw" role="tab" type="button" data-mode="raw" aria-selected="true" aria-controls="polishPanel">${t(CRAFT_COPY.tabRaw, lang)}</button>
          <button id="tabPolished" role="tab" type="button" data-mode="polished" aria-selected="false" aria-controls="polishPanel">${t(CRAFT_COPY.tabPolished, lang)}</button>
          <span class="seg__thumb" aria-hidden="true"></span>
        </div>
      </div>
      <div class="polish__card" id="polishPanel" role="tabpanel" aria-labelledby="tabRaw">
        <div class="polish__bar">
          <span class="polish__rec"><i></i><span id="polishLabel">${t(CRAFT_COPY.labelRaw, lang)}</span></span>
          <span class="polish__chip">${t(CRAFT_COPY.chip, lang)}</span>
        </div>
        <p class="polish__text" id="polishText" aria-live="polite"></p>
        <div class="polish__meta">
          <span><b id="mFill">0</b> ${t(CRAFT_COPY.metaSyntax, lang)}</span>
          <span><b id="mVocab">0</b> ${t(CRAFT_COPY.metaLinks, lang)}</span>
          <span><b id="mWords">0</b> ${t(CRAFT_COPY.metaChars, lang)}</span>
        </div>
      </div>
    </div>

    <div class="e-h" id="eH">
      <div class="e-h__sticky">
        <div class="e-h__track" id="eTrack">
          <div class="e-panel e-panel--intro">
            <span class="kicker kicker--dark">${t(CRAFT_COPY.horizKicker, lang)}</span>
            <h3 class="e-intro">${nlText(CRAFT_COPY.horizTitle)}</h3>
            <p>${t(CRAFT_COPY.horizBody, lang)}</p>
            <div class="e-h__progress"><i id="eProg"></i></div>
          </div>
          ${CRAFT_COPY.panels
            .map(
              (p) => `
            <figure class="e-panel">
              <div class="e-media e-media--${p.kind}">
                ${p.images.map((img) => `<img src="${img.src}" alt="${t(img.alt, lang)}" width="1080" height="2424" decoding="async" />`).join('')}
              </div>
              <figcaption>
                <span>${p.num}</span>
                ${t(p.title, lang)}
                ${
                  typeof p.statCount === 'number'
                    ? `<span class="e-stat">${t(p.statBefore ?? { en: '', zh: '' }, lang)}<b data-count="${p.statCount}">0</b>${t(p.statAfter ?? { en: '', zh: '' }, lang)}</span>`
                    : ''
                }
              </figcaption>
            </figure>`,
            )
            .join('')}
        </div>
      </div>
    </div>
  </section>

  <!-- ===================================================================
       CHAPTER 03 — WEAVE & SAFE ARCHITECTURE (#weave — Deep Teal #00303a)
       =================================================================== -->
  <section class="ch ch--weave" id="weave" data-bg="#00303a" data-theme="dark">
    <div class="f-hero">
      <div class="f-hero__viz" id="fViz">
        <canvas id="fCanvas" aria-hidden="true"></canvas>
        <img class="f-orb" src="assets/logo.svg" alt="" width="92" height="92" />
      </div>
      <div class="f-hero__text">
        <div class="ch__tag">
          <img class="ch__logo" src="assets/logo.svg" alt="" width="26" height="26" />
          <span>${t(WEAVE_COPY.tag, lang)}</span>
        </div>
        <h2 class="ch__title split">${t(WEAVE_COPY.title, lang)}</h2>
        <p class="f-sub">${t(WEAVE_COPY.sub, lang)}</p>
        <div class="ctas">
          <a class="btn btn--mint" href="#gemma">${iconUse('i-spark')}<span>${t(WEAVE_COPY.ctaPrimary, lang)}</span></a>
          <a class="btn btn--notify" href="#get">${iconUse('i-arrow')}<span>${t(WEAVE_COPY.ctaSecondary, lang)}</span></a>
        </div>
      </div>
    </div>

    <div class="wrap">
      <p class="g-desc f-desc words">${t(WEAVE_COPY.statement, lang)}</p>
    </div>

    <div class="wrap f-stack">
      ${WEAVE_COPY.cards
        .map(
          (card, idx) => `
        <article class="f-card" style="--i:${idx}">
          <div class="f-card__text">
            <span class="badge">${t(card.badge, lang)}</span>
            <h3>${t(card.title, lang)}</h3>
            <p>${t(card.body, lang)}</p>
            <ul class="f-card__list">
              ${card.bullets.map((b) => `<li>${t(b, lang)}</li>`).join('')}
            </ul>
          </div>
          <div class="f-card__media" style="--mbg:${card.mbg}">
            ${card.images.map((im) => `<img src="${im.src}" alt="${t(im.alt, lang)}" width="1080" height="2424" decoding="async" />`).join('')}
          </div>
        </article>`,
        )
        .join('')}
    </div>
  </section>

  <!-- ===================================================================
       CHAPTER 04 — EMBEDDINGGEMMA 2 (#gemma — Obsidian #06070a)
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
        <p class="gemma__note" id="probeExplanation" aria-live="polite" style="margin-top:14px;font-size:14px;color:rgba(255,255,255,0.72)"></p>
      </div>
    </div>

    <div class="wrap gemma__cols">
      ${GEMMA_COPY.cards
        .map(
          (card) => `
        <article class="gm-card reveal">
          <span class="kicker">${t(card.kicker, lang)}</span>
          <h3>${t(card.title, lang)}</h3>
          <p>${t(card.body, lang)}</p>
          <div class="gm-used">
            <a href="${card.linkHref}">${iconUse('i-arrow')}<span>${t(card.linkLabel, lang)}</span></a>
          </div>
        </article>`,
        )
        .join('')}
    </div>
  </section>

  <!-- ===================================================================
       GET LOOMA & BUILD MATRIX (#get)
       =================================================================== -->
  <section class="get" id="get" data-bg="#06070a" data-theme="dark">
    <div class="wrap">
      <h2 class="get__title split">${nlText(GET_COPY.title)}</h2>
      <div class="matrix" role="table" aria-label="${lang === 'zh' ? 'Looma 规格与获取矩阵' : 'Looma specifications and downloads'}">
        <div class="mx-row mx-row--head" role="row">
          ${GET_COPY.cols.map((c) => `<span role="columnheader">${t(c, lang)}</span>`).join('')}
        </div>
        ${GET_COPY.rows
          .map(
            (row) => `
          <div class="mx-row" role="row" style="--c:${row.accent}">
            <a role="rowheader" class="mx-app" href="${row.target}">
              ${renderMatrixIcon(row.icon)}
              <span>${t(row.name, lang)}<small>${t(row.sub, lang)}</small></span>
            </a>
            ${row.cells
              .map((cell) => {
                if (cell.kind === 'link' || cell.kind === 'dashed') {
                  const ext = cell.href?.startsWith('http');
                  return `<div role="cell" class="mx-cell">
                    <span class="mx-plat" aria-hidden="true">${t(cell.label, lang)}</span>
                    <a class="mx-dl ${cell.kind === 'dashed' ? 'mx-dl--early' : ''}" href="${cell.href}" ${ext ? 'target="_blank" rel="noopener"' : ''}><i></i>${t(cell.text, lang)}</a>
                  </div>`;
                }
                return `<div role="cell" class="mx-cell">
                  <span class="mx-plat" aria-hidden="true">${t(cell.label, lang)}</span>
                  <span class="mx-spec">${t(cell.text, lang)}</span>
                </div>`;
              })
              .join('')}
          </div>`,
          )
          .join('')}
      </div>

      <div class="build-bar">
        <code>${escapeHtml(GET_COPY.buildCommand)}</code>
        <button class="mx-dl" id="copyBuildBtn" type="button" style="--c:#81c995">
          <i></i>
          <span>${t(GET_COPY.copyLabel, lang)}</span>
        </button>
      </div>
    </div>
  </section>

  <!-- ===================================================================
       FAQ (#faq)
       =================================================================== -->
  <section class="faq" id="faq" data-bg="#0a0b0d" data-theme="dark">
    <div class="wrap">
      <div class="faq__head">
        <h2 class="faq__title split">${nlText(FAQ_COPY.title)}</h2>
        <p>${t(FAQ_COPY.sub, lang)} <a href="${GITHUB_URL}" target="_blank" rel="noopener">${t(FAQ_COPY.subLink, lang)}</a></p>
      </div>

      ${FAQ_COPY.groups
        .map(
          (g) => `
        <div class="faq__group" id="${g.id}" style="--c:${g.accent}">
          <h3 class="faq__app">
            ${g.icon === 'gallery' ? iconUse('g-logo') : g.icon === 'cpu' ? iconUse('i-cpu') : '<img src="assets/logo.svg" alt="" width="40" height="40" />'}
            <span>${t(g.title, lang)}<small>${t(g.sub, lang)}</small></span>
          </h3>
          <div class="faq__list">
            ${g.items
              .map(
                (it) => `
              <details class="faq__item">
                <summary>${t(it.q, lang)}</summary>
                <div class="faq__a"><p>${it.a[lang]}</p></div>
              </details>`,
              )
              .join('')}
          </div>
        </div>`,
        )
        .join('')}
    </div>
  </section>
</main>

<footer class="foot" data-bg="#06070a" data-theme="dark">
  <div class="wrap foot__main">
    <div class="foot__intro">
      <div class="foot__brand">
        <img src="assets/logo.svg" alt="" width="24" height="24" />
        <span>Looma v0.4.0</span>
      </div>
      <p>${t(FOOTER_COPY.intro, lang)}</p>
    </div>

    <nav class="foot__col" aria-labelledby="footArch">
      <h2 id="footArch">${t(FOOTER_COPY.colArch, lang)}</h2>
      <ul class="foot__list foot__list--2">
        ${FOOTER_COPY.linksArch.map((l) => `<li><a href="${l.href}">${t(l.label, lang)}</a></li>`).join('')}
      </ul>
    </nav>

    <nav class="foot__col" aria-labelledby="footProj">
      <h2 id="footProj">${t(FOOTER_COPY.colProject, lang)}</h2>
      <ul class="foot__list">
        ${FOOTER_COPY.linksProject
          .map(
            (l) =>
              `<li><a href="${l.href}" ${l.external ? 'target="_blank" rel="noopener"' : ''}>${l.external ? iconUse('i-github') : ''}${t(l.label, lang)}</a></li>`,
          )
          .join('')}
      </ul>
    </nav>
  </div>

  <div class="wrap foot__legal">
    <span>${t(FOOTER_COPY.copyright, lang)}</span>
    <a href="${RELEASES_URL}" target="_blank" rel="noopener">${lang === 'zh' ? 'v0.4.0 发布页' : 'GitHub Releases'}</a>
    <a href="#top">${lang === 'zh' ? '回到顶部' : 'Back to top'}</a>
  </div>

  <div class="wrap">
    <div class="foot__big" id="footBig">${t(FOOTER_COPY.bigWord, lang)}</div>
  </div>
</footer>
`;
}
