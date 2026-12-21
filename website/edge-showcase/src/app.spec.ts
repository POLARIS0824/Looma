import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { LoomaEdgeApp } from './app';
import { GET_COPY, PAGE_META } from './data/content';

describe('Looma Showcase', () => {
  let root: HTMLDivElement;
  let app: LoomaEdgeApp;
  let origRAF: typeof window.requestAnimationFrame;
  let origCAF: typeof window.cancelAnimationFrame;
  let origScrollTo: typeof window.scrollTo;
  let origGetContext: typeof HTMLCanvasElement.prototype.getContext;
  let origClipboard: Clipboard | undefined;
  let origInnerWidth: number;

  beforeEach(() => {
    window.localStorage.clear();
    document.body.className = 'is-loading';
    document.head.innerHTML = '<meta name="description" content="" /><meta name="theme-color" content="#ffffff" />';
    root = document.createElement('div');
    document.body.appendChild(root);

    origRAF = window.requestAnimationFrame;
    origCAF = window.cancelAnimationFrame;
    origScrollTo = window.scrollTo;
    origGetContext = HTMLCanvasElement.prototype.getContext;
    origClipboard = navigator.clipboard;
    origInnerWidth = window.innerWidth;

    window.requestAnimationFrame = ((cb: FrameRequestCallback) => {
      return window.setTimeout(() => cb(performance.now()), 0);
    }) as typeof window.requestAnimationFrame;
    window.cancelAnimationFrame = (id) => window.clearTimeout(id);
    window.scrollTo = vi.fn();
    HTMLCanvasElement.prototype.getContext = (() => null) as unknown as typeof HTMLCanvasElement.prototype.getContext;

    app = new LoomaEdgeApp(root, 'en');
    app.mount();
  });

  afterEach(() => {
    app.destroy();
    root.remove();
    window.requestAnimationFrame = origRAF;
    window.cancelAnimationFrame = origCAF;
    window.scrollTo = origScrollTo;
    HTMLCanvasElement.prototype.getContext = origGetContext;
    Object.defineProperty(navigator, 'clipboard', {
      value: origClipboard,
      configurable: true,
      writable: true,
    });
    Object.defineProperty(window, 'innerWidth', {
      value: origInnerWidth,
      configurable: true,
      writable: true,
    });
    vi.restoreAllMocks();
  });

  it('renders all redesigned light-first bands plus dark EmbeddingGemma section', () => {
    expect(app.getLang()).toBe('en');
    expect(document.title).toBe(PAGE_META.en.title);
    expect(root.querySelector('#top .hero-card')).not.toBeNull();
    expect(root.querySelector('#how .flow-stage')).not.toBeNull();
    expect(root.querySelector('#showcase .showcase__track')).not.toBeNull();
    expect(root.querySelector('#explore .explore__cards')).not.toBeNull();
    expect(root.querySelector('#gemma #embCanvas')).not.toBeNull();
    expect(root.querySelector('#privacy')).not.toBeNull();
    expect(root.querySelector('#faq')).not.toBeNull();
    expect(root.querySelector('#get')).not.toBeNull();
    expect(root.querySelectorAll('.stage-slide').length).toBe(5);
    expect(root.querySelectorAll('.ecard').length).toBe(4);
    expect(root.querySelectorAll('.skip-link').length).toBe(1);
    expect(root.querySelector('nav#mobileDrawer')).not.toBeNull();
    expect(root.querySelector('.cursor')).toBeNull();
    expect(root.querySelector('#eWave')).toBeNull();
  });

  it('switches copy cleanly between English and Simplified Chinese with persistence', () => {
    const langBtn = root.querySelector<HTMLButtonElement>('#langToggle');
    expect(langBtn).not.toBeNull();
    langBtn?.click();

    expect(app.getLang()).toBe('zh');
    expect(window.localStorage.getItem('looma-edge-lang')).toBe('zh');
    expect(document.documentElement.lang).toBe('zh-CN');
    expect(document.title).toBe(PAGE_META.zh.title);
    expect(document.querySelector<HTMLMetaElement>('meta[name="description"]')?.content).toBe(PAGE_META.zh.description);
    expect(root.querySelector('#how .section-title')?.textContent).toContain('磁盘纯文件');

    root.querySelector<HTMLButtonElement>('#langToggle')?.click();
    expect(app.getLang()).toBe('en');
    expect(document.documentElement.lang).toBe('en');
  });

  it('switches hero slides and showcase carousel dots interactively', () => {
    const heroDot2 = root.querySelector<HTMLButtonElement>('[data-hero-dot="1"]');
    heroDot2?.click();
    expect(root.querySelector('[data-hero-slide="1"]')?.classList.contains('is-active')).toBe(true);

    const showcaseDot2 = root.querySelector<HTMLButtonElement>('[data-showcase-dot="2"]');
    showcaseDot2?.click();
    expect(root.querySelector('.stage-slide[data-slide="2"]')?.classList.contains('is-active')).toBe(true);
    expect(root.querySelector('#showcaseTitle')?.textContent).toContain('Vault Home');
  });

  it('toggles Source <-> Reading morph via click and keyboard arrows', () => {
    const polishRoot = root.querySelector('#polish');
    const tabRaw = root.querySelector<HTMLButtonElement>('#tabRaw');
    const tabPol = root.querySelector<HTMLButtonElement>('#tabPolished');
    const panel = root.querySelector<HTMLElement>('#polishPanel');
    expect(polishRoot?.classList.contains('is-polished')).toBe(false);
    expect(panel?.getAttribute('aria-labelledby')).toBe('tabRaw');

    tabPol?.click();
    expect(polishRoot?.classList.contains('is-polished')).toBe(true);
    expect(panel?.getAttribute('aria-labelledby')).toBe('tabPolished');

    tabPol?.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowLeft', bubbles: true }));
    expect(polishRoot?.classList.contains('is-polished')).toBe(false);
    expect(tabRaw?.getAttribute('aria-selected')).toBe('true');
  });

  it('switches Gemma semantic vs keyword probes interactively and keeps factual copy consistent', () => {
    const kw = root.querySelector('#probeKeywordBox');
    const sem = root.querySelector('#probeSemanticBox');
    const exp = root.querySelector('#probeExplanation');
    expect(kw?.textContent).toContain('0 exact keyword hits');
    expect(sem?.textContent).toContain('Cold brew.md');
    expect(exp?.textContent).not.toContain('milk');

    const zhCardBtn = root.querySelector<HTMLButtonElement>('.probe-pill[data-probe="cards-zh"]');
    zhCardBtn?.click();
    expect(zhCardBtn?.getAttribute('aria-pressed')).toBe('true');
    expect(sem?.textContent).toContain('Reading/读书笔记.md');
    expect(sem?.textContent).toContain('Reading/Zettelkasten method.md');
  });

  it('copies the Gradle build command and handles mobile drawer state', async () => {
    const writeText = vi.fn().mockResolvedValue(undefined);
    Object.defineProperty(navigator, 'clipboard', {
      value: { writeText },
      configurable: true,
      writable: true,
    });

    const copyBtn = root.querySelector<HTMLButtonElement>('#copyBuildBtn');
    copyBtn?.click();
    await Promise.resolve();
    await Promise.resolve();
    expect(writeText).toHaveBeenCalledWith(GET_COPY.buildCommand);
    expect(copyBtn?.querySelector('span')?.textContent).toBe(GET_COPY.copiedLabel.en);

    const menuBtn = root.querySelector<HTMLButtonElement>('#navMenuBtn');
    const drawer = root.querySelector<HTMLElement>('#mobileDrawer');
    menuBtn?.click();
    expect(drawer?.classList.contains('is-open')).toBe(true);
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    expect(drawer?.classList.contains('is-open')).toBe(false);
  });

  it('cleans up DOM on destroy()', () => {
    app.destroy();
    expect(root.innerHTML).toBe('');
  });
});
