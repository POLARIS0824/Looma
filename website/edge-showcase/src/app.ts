import {
  $,
  $$,
  ensureGlobalPointerListener,
  LifecycleRegistry,
} from './core/runtime';
import { Lang, VIDEO_REELS, WHY_COPY } from './data/content';
import { initFooterWord, initMagnetic, initCursor, initThemesAndNav, runPreloader } from './effects/chrome';
import { initHorizontal, initPolishDemo, initWaveform } from './effects/craft';
import { initAgentTrace, initArchInspector, initChapterRail, initSyncSimulator } from './effects/defense';
import {
  initGalleryFeatures,
  initGalleryPhysics,
  initGalleryVideo,
  initIndexHover,
  initMarquee,
} from './effects/gallery';
import { initCopyBuildCommand, initEmbedding, initGemmaProbe } from './effects/gemma';
import { initHeroCanvas, initHeroFade } from './effects/hero';
import { initReveals, initScrollWords, splitHero, splitWords } from './effects/text';
import { initConstellation, initStackCards } from './effects/weave';
import { renderAppMarkup } from './render/sections';

const STORAGE_KEY = 'looma-edge-lang';

export class LoomaEdgeApp {
  private registry = new LifecycleRegistry();
  private lang: Lang = 'zh';

  constructor(private readonly root: HTMLElement, initialLang?: Lang) {
    ensureGlobalPointerListener();
    this.lang = initialLang ?? this.detectInitialLang();
  }

  private detectInitialLang(): Lang {
    try {
      const saved = window.localStorage?.getItem(STORAGE_KEY);
      if (saved === 'en' || saved === 'zh') return saved;
    } catch {
      // Ignore storage access restriction.
    }
    return 'zh';
  }

  getLang(): Lang {
    return this.lang;
  }

  mount(): void {
    this.renderAndHydrate();
    runPreloader(this.registry);
  }

  setLang(next: Lang): void {
    if (next === this.lang) return;
    this.lang = next;
    try {
      window.localStorage?.setItem(STORAGE_KEY, next);
    } catch {
      // Ignore storage restriction.
    }
    const prevRatio =
      document.documentElement.scrollHeight > window.innerHeight
        ? window.scrollY / (document.documentElement.scrollHeight - window.innerHeight)
        : 0;

    this.registry.disposeAll();
    this.registry = new LifecycleRegistry();
    this.renderAndHydrate();
    document.body.classList.remove('is-loading');
    document.body.classList.add('is-loaded');

    const scrollRaf = requestAnimationFrame(() => {
      const maxScroll = Math.max(0, document.documentElement.scrollHeight - window.innerHeight);
      window.scrollTo({ top: Math.round(prevRatio * maxScroll), behavior: 'instant' as ScrollBehavior });
    });
    this.registry.onCleanup(() => cancelAnimationFrame(scrollRaf));
  }

  destroy(): void {
    this.registry.disposeAll();
  }

  private renderAndHydrate(): void {
    document.documentElement.lang = this.lang === 'zh' ? 'zh-CN' : 'en';
    document.title =
      this.lang === 'zh'
        ? 'Looma v0.5.0 — 本地优先 Markdown 笔记、端侧语义检索与 ADK 助手（项目答辩展示）'
        : 'Looma v0.5.0 — Local-First Markdown Notes, Semantic Search & ADK Agent (Defense Showcase)';
    this.root.innerHTML = renderAppMarkup(this.lang);

    const reg = this.registry;

    // 1. Text splitting first so element widths stabilize before interactive observers measure.
    splitHero();
    $$('.split', this.root).forEach(splitWords);

    // 2. Global chrome & reveal observers
    initThemesAndNav(reg);
    initChapterRail(reg);
    initReveals(reg);
    initScrollWords($('#manifesto', this.root), WHY_COPY.manifesto[this.lang].keys, reg);
    $$('.g-desc', this.root).forEach((el) => initScrollWords(el, [], reg));

    // 3. Chapter animations & physics
    initHeroCanvas(reg);
    initHeroFade(reg);
    initIndexHover(reg);
    initGalleryPhysics(reg);
    initGalleryVideo(VIDEO_REELS, this.lang, reg);
    initGalleryFeatures(reg);
    initMarquee(reg);

    // 4. Craft, ADK Agent & Weave/Sync chapters
    initWaveform(reg);
    initPolishDemo(this.lang, reg);
    initHorizontal(reg);
    initAgentTrace(this.lang, reg);
    initSyncSimulator(this.lang);
    initConstellation(reg);
    initStackCards(reg);

    // 5. EmbeddingGemma 2 + Architecture Inspector + Interactive controls + Footer
    initEmbedding(this.lang, reg);
    initGemmaProbe(this.lang);
    initArchInspector(this.lang);
    initCopyBuildCommand(this.lang);
    initFooterWord(reg);
    initCursor(reg);
    initMagnetic();

    // 6. Wire bilingual switcher
    const langBtn = $<HTMLButtonElement>('#langToggle', this.root);
    if (langBtn) {
      langBtn.addEventListener('click', () => {
        this.setLang(this.lang === 'en' ? 'zh' : 'en');
      });
    }
  }
}
