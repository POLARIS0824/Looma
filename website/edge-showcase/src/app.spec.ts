import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { LoomaEdgeApp } from './app';
import { GET_COPY, PAGE_META } from './data/content';

describe('Looma Edge Showcase', () => {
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
    document.head.innerHTML = '<meta name="description" content="" /><meta name="theme-color" content="#0a0b0d" />';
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

  it('renders all primary Edge-inspired chapters for Looma v0.4.0 in English by default', () => {
    expect(app.getLang()).toBe('en');
    expect(document.title).toBe(PAGE_META.en.title);
    expect(root.querySelector('#top')).not.toBeNull();
    expect(root.querySelector('#why')).not.toBeNull();
    expect(root.querySelector('#gallery')).not.toBeNull();
    expect(root.querySelector('#craft')).not.toBeNull();
    expect(root.querySelector('#weave')).not.toBeNull();
    expect(root.querySelector('#gemma')).not.toBeNull();
    expect(root.querySelector('#get')).not.toBeNull();
    expect(root.querySelector('#faq')).not.toBeNull();
    expect(root.querySelectorAll('.g-body').length).toBeGreaterThanOrEqual(11);
    expect(root.querySelectorAll('.phone-card').length).toBe(22);
    expect(root.querySelectorAll('.phone-card[aria-hidden="true"]').length).toBe(11);
    expect(root.querySelectorAll('.skip-link').length).toBe(1);
    expect(root.querySelector('nav#mobileDrawer')).not.toBeNull();
  });

  it('switches copy smoothly between English and Simplified Chinese with persistence and meta updates', () => {
    const langBtn = root.querySelector<HTMLButtonElement>('#langToggle');
    expect(langBtn).not.toBeNull();
    langBtn?.click();

    expect(app.getLang()).toBe('zh');
    expect(window.localStorage.getItem('looma-edge-lang')).toBe('zh');
    expect(document.documentElement.lang).toBe('zh-CN');
    expect(document.title).toBe(PAGE_META.zh.title);
    expect(document.querySelector<HTMLMetaElement>('meta[name="description"]')?.content).toBe(PAGE_META.zh.description);
    expect(root.querySelector('#gallery .ch__title')?.textContent).toContain('真正属于你的私密');
    expect(root.querySelector('#craft .polish__head')?.textContent).toContain('Markdown 源码');

    root.querySelector<HTMLButtonElement>('#langToggle')?.click();
    expect(app.getLang()).toBe('en');
    expect(window.localStorage.getItem('looma-edge-lang')).toBe('en');
    expect(document.documentElement.lang).toBe('en');
    expect(document.title).toBe(PAGE_META.en.title);
  });

  it('switches Gemma semantic vs keyword probes interactively and updates aria-pressed', () => {
    const kw = root.querySelector('#probeKeywordBox');
    const sem = root.querySelector('#probeSemanticBox');
    expect(kw?.textContent).toContain('0 exact keyword hits');
    expect(sem?.textContent).toContain('Cold brew.md');

    const zhCardBtn = root.querySelector<HTMLButtonElement>('.probe-pill[data-probe="cards-zh"]');
    expect(zhCardBtn).not.toBeNull();
    expect(zhCardBtn?.getAttribute('aria-pressed')).toBe('false');
    zhCardBtn?.click();

    expect(zhCardBtn?.getAttribute('aria-pressed')).toBe('true');
    expect(sem?.textContent).toContain('Reading/读书笔记.md');
    expect(sem?.textContent).toContain('Reading/Zettelkasten method.md');
  });

  it('toggles Craft Markdown source and Reading + Weave preview via click and keyboard arrows', () => {
    const polishRoot = root.querySelector('#polish');
    const tabRaw = root.querySelector<HTMLButtonElement>('#tabRaw');
    const tabPol = root.querySelector<HTMLButtonElement>('#tabPolished');
    const panel = root.querySelector<HTMLElement>('#polishPanel');
    expect(polishRoot?.classList.contains('is-polished')).toBe(false);
    expect(panel?.getAttribute('aria-labelledby')).toBe('tabRaw');

    tabPol?.click();
    expect(polishRoot?.classList.contains('is-polished')).toBe(true);
    expect(panel?.getAttribute('aria-labelledby')).toBe('tabPolished');
    expect(root.querySelector('#polishLabel')?.textContent).toContain('multiplatform-markdown-renderer');

    tabPol?.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowLeft', bubbles: true }));
    expect(polishRoot?.classList.contains('is-polished')).toBe(false);
    expect(tabRaw?.getAttribute('aria-selected')).toBe('true');
    expect(panel?.getAttribute('aria-labelledby')).toBe('tabRaw');
  });

  it('supports keyboard activation on gallery steps and chapter jump on video', () => {
    const tile = root.querySelector<HTMLElement>('#gTile');
    const step2 = root.querySelector<HTMLElement>('.g-step[data-step="2"]');
    expect(tile?.dataset.active).toBe('0');
    step2?.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
    expect(tile?.dataset.active).toBe('2');
    expect(step2?.classList.contains('is-active')).toBe(true);

    const video = root.querySelector<HTMLVideoElement>('#gVideo video');
    const playBtn = root.querySelector<HTMLButtonElement>('#gVideoBtn');
    const chBtn = root.querySelectorAll<HTMLButtonElement>('.g-chapter-btn')[2];
    expect(video).not.toBeNull();
    expect(playBtn?.getAttribute('aria-label')).toBe('Play video');
    Object.defineProperty(video!, 'readyState', { value: 1, configurable: true });
    vi.spyOn(video!, 'play').mockResolvedValue(undefined);
    chBtn?.click();
    expect(video?.currentTime).toBe(Number(chBtn.dataset.time));
    expect(chBtn?.classList.contains('is-active')).toBe(true);
  });

  it('copies the Gradle build command safely and closes mobile drawer on Escape and desktop resize', async () => {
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

    menuBtn?.click();
    expect(drawer?.classList.contains('is-open')).toBe(true);
    Object.defineProperty(window, 'innerWidth', { value: 1280, configurable: true, writable: true });
    window.dispatchEvent(new Event('resize'));
    expect(drawer?.classList.contains('is-open')).toBe(false);
  });

  it('cleans up DOM and active state on destroy()', () => {
    app.destroy();
    expect(root.innerHTML).toBe('');
  });
});
