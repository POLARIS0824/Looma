import { $, ensureGlobalPointerListener, LifecycleRegistry } from './core/runtime';
import { Lang, PAGE_META, VIDEO_REELS } from './data/content';
import {
  initAgentStage,
  initArchStage,
  initHighlightsCarousel,
  initLightbox,
  initShotGroupSwitcher,
  initSyncStage,
} from './effects/anim-stages';
import { initThemesAndNav, runPreloader } from './effects/chrome';
import { initPolishDemo } from './effects/craft';
import { initGalleryVideo } from './effects/gallery';
import { initCopyBuildCommand, initEmbedding, initGemmaProbe } from './effects/gemma';
import { initHeroParallax, initHeroSlides } from './effects/hero-deck';
import { initShowcaseCarousel } from './effects/showcase';
import { initReveals } from './effects/text';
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
      const param = new URLSearchParams(window.location.search).get('lang');
      if (param === 'en' || param === 'zh') return param;
    } catch {
      // Ignore invalid URL query access.
    }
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
    document.body.classList.remove('is-loading');
    document.body.classList.add('is-loaded');
    this.renderAndHydrate();

    const restoreScroll = () => {
      const maxScroll = Math.max(0, document.documentElement.scrollHeight - window.innerHeight);
      window.scrollTo({ top: Math.round(prevRatio * maxScroll), behavior: 'instant' });
    };
    restoreScroll();
    document.dispatchEvent(new CustomEvent('app:loaded', { detail: { lang: this.lang } }));

    if (typeof requestAnimationFrame === 'function') {
      const scrollRaf = requestAnimationFrame(() => {
        restoreScroll();
      });
      this.registry.onCleanup(() => cancelAnimationFrame(scrollRaf));
    }
  }

  destroy(): void {
    const video = $<HTMLVideoElement>('#gVideo video', this.root);
    if (video && !video.paused) {
      try {
        video.pause?.();
      } catch {
        // Ignore unimplemented pause in jsdom.
      }
    }
    this.registry.disposeAll();
    this.root.innerHTML = '';
  }

  private renderAndHydrate(): void {
    document.documentElement.lang = this.lang === 'zh' ? 'zh-CN' : 'en';
    document.title = PAGE_META[this.lang].title;
    const metaDesc = $<HTMLMetaElement>('meta[name="description"]');
    if (metaDesc) {
      metaDesc.content = PAGE_META[this.lang].description;
    }
    this.root.innerHTML = renderAppMarkup(this.lang);

    const reg = this.registry;

    // 1. Global chrome & smooth section reveals
    initThemesAndNav(reg);
    initReveals(reg);

    // 2. Inset rounded Hero ("Weave your thoughts.") + parallax cards
    initHeroSlides(reg);
    initHeroParallax(reg);

    // 3. Edge-peeking Showcase carousel (Arch Mind-Map, ADK Stepper, Sync Flow, Morph, Video, Shots)
    initShowcaseCarousel(this.lang, reg);
    initArchStage(this.lang, reg);
    initAgentStage(this.lang, reg);
    initSyncStage(this.lang, reg);
    initPolishDemo(this.lang, reg);
    initGalleryVideo(VIDEO_REELS, this.lang, reg);
    initShotGroupSwitcher(this.lang, reg);
    initLightbox(reg);

    // 4. Sine-wave highlights carousel
    initHighlightsCarousel(this.lang, reg);

    // 5. Preserved EmbeddingGemma 2 dark 3D vector convergence & interactive probe
    initEmbedding(this.lang, reg);
    initGemmaProbe(this.lang, reg);

    // 6. Copy CI command & language switcher
    initCopyBuildCommand(this.lang, reg);
    const langBtn = $<HTMLButtonElement>('#langToggle', this.root);
    if (langBtn) {
      reg.listen(langBtn, 'click', () => {
        this.setLang(this.lang === 'en' ? 'zh' : 'en');
      });
    }
  }
}
