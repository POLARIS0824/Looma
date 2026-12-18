import {
  $,
  $$,
  ensureGlobalPointerListener,
  LifecycleRegistry,
} from './core/runtime';
import { GALLERY_COPY, Lang, PAGE_META, WHY_COPY } from './data/content';
import { initFooterWord, initMagnetic, initCursor, initThemesAndNav, runPreloader } from './effects/chrome';
import { initHorizontal, initPolishDemo, initWaveform } from './effects/craft';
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
  private lang: Lang = 'en';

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
    return 'en';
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
    $<HTMLElement>('.cursor', this.root)?.classList.remove('is-on', 'is-link', 'is-drag');
    const video = $<HTMLVideoElement>('#gVideo video', this.root);
    if (video && !video.paused) {
      video.pause?.();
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

    // 1. Text splitting first so element widths stabilize before interactive observers measure.
    splitHero();
    $$('.split', this.root).forEach(splitWords);

    // 2. Global chrome & reveal observers
    initThemesAndNav(reg);
    initReveals(reg);
    initScrollWords($('#manifesto', this.root), WHY_COPY.manifesto[this.lang].keys, reg);
    $$('.g-desc', this.root).forEach((el) => initScrollWords(el, [], reg));

    // 3. Chapter animations & physics
    initHeroCanvas(reg);
    initHeroFade(reg);
    initIndexHover(reg);
    initGalleryPhysics(reg);
    initGalleryVideo(GALLERY_COPY.chapters, reg);
    initGalleryFeatures(reg);
    initMarquee(reg);

    // 4. Craft & Weave chapters
    initWaveform(reg);
    initPolishDemo(this.lang, reg);
    initHorizontal(reg);
    initConstellation(reg);
    initStackCards(reg);

    // 5. EmbeddingGemma 2 + Interactive controls + Footer
    initEmbedding(this.lang, reg);
    initGemmaProbe(this.lang, reg);
    initCopyBuildCommand(this.lang, reg);
    initFooterWord(reg);
    initCursor(reg);
    initMagnetic(reg);

    // 6. Wire bilingual switcher
    const langBtn = $<HTMLButtonElement>('#langToggle', this.root);
    if (langBtn) {
      reg.listen(langBtn, 'click', () => {
        this.setLang(this.lang === 'en' ? 'zh' : 'en');
      });
    }
  }
}
