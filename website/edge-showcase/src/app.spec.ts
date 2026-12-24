import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { LoomaEdgeApp } from './app';
import { GET_COPY, HIGHLIGHTS_COPY, PAGE_META, VIDEO_REELS } from './data/content';

describe('Looma v0.5.0 Showcase (Notebook Style)', () => {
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

    app = new LoomaEdgeApp(root, 'zh');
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

  it('renders clean notebook.google sections, Weave your thoughts slogan, and dark EmbeddingGemma band', () => {
    expect(app.getLang()).toBe('zh');
    expect(document.title).toBe(PAGE_META.zh.title);
    expect(root.querySelector('#top .hero-title')?.textContent).toContain('Weave your');
    expect(root.querySelector('#top .hero-title')?.textContent).toContain('thoughts.');
    expect(root.querySelector('#how .flow-stage')).not.toBeNull();
    expect(root.querySelectorAll('.stage-slide').length).toBe(6);
    expect(root.querySelectorAll('.ecard').length).toBe(4);
    expect(root.querySelector('#highlights .quotes__wave')).not.toBeNull();
    expect(root.querySelector('#gemma #embCanvas')).not.toBeNull();
    expect(root.querySelector('#privacy')).not.toBeNull();
    expect(root.querySelector('#faq')).not.toBeNull();
    expect(root.querySelector('#get')).not.toBeNull();
    expect(root.querySelector('.chapter-rail')).toBeNull();
  });

  it('switches cleanly between Simplified Chinese and English with persistence', () => {
    root.querySelector<HTMLButtonElement>('#langToggle')?.click();
    expect(app.getLang()).toBe('en');
    expect(window.localStorage.getItem('looma-edge-lang')).toBe('en');
    expect(document.documentElement.lang).toBe('en');
    expect(root.querySelector('#how .section-title')?.textContent).toContain('How Looma works');

    root.querySelector<HTMLButtonElement>('#langToggle')?.click();
    expect(app.getLang()).toBe('zh');
    expect(document.documentElement.lang).toBe('zh-CN');
  });

  it('switches interactive animated showcase stages: Arch Mind-Map, ADK Stepper, Sync Flow, Video & Shots', () => {
    // Stage 0: Architecture mind map node selection
    root.querySelector<HTMLButtonElement>('[data-arch-node="core"]')?.click();
    expect(root.querySelector('#archLeaves')?.textContent).toContain('markdown (7) Pure JVM');

    // Stage 1: ADK reasoning stepper & local/cloud mode toggle
    root.querySelector<HTMLButtonElement>('[data-agent-mode="cloud"]')?.click();
    expect(root.querySelector('#agentModeDesc')?.textContent).toContain('Keystore AES-256-GCM');
    root.querySelector<HTMLButtonElement>('[data-agent-step="2"]')?.click();
    expect(root.querySelector('[data-agent-step="2"]')?.classList.contains('is-active')).toBe(true);

    // Stage 2: SyncPlanner scenario tabs
    root.querySelector<HTMLButtonElement>('[data-sync-tab="conflict"]')?.click();
    expect(root.querySelector('#syncSummary')?.textContent).toContain('conflicted copy');

    // Stage 4: 3-reel real device video & speed toggle
    root.querySelector<HTMLButtonElement>('[data-showcase-dot="4"]')?.click();
    expect(root.querySelector('.stage-slide[data-slide="4"]')?.classList.contains('is-active')).toBe(true);
    root.querySelector<HTMLButtonElement>('.g-reel-btn[data-reel="adk-agent"]')?.click();
    expect(root.querySelector('#gVideo source')?.getAttribute('src')).toBe(VIDEO_REELS[2].src);
    const speedBtn = root.querySelector<HTMLButtonElement>('#gVideoSpeed');
    speedBtn?.click();
    expect(speedBtn?.textContent).toBe('1.5×');

    // Stage 5: Screenshot group switcher & zoom lightbox
    root.querySelector<HTMLButtonElement>('[data-shot-group="ai"]')?.click();
    const firstShot = root.querySelector<HTMLButtonElement>('#shotsTrioHost [data-zoom-src]');
    expect(firstShot?.dataset.zoomSrc).toContain('agent.png');
    firstShot?.click();
    expect(root.querySelector('#mediaLightbox')?.classList.contains('is-open')).toBe(true);
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    expect(root.querySelector('#mediaLightbox')?.classList.contains('is-open')).toBe(false);
  });

  it('toggles Source <-> Reading morph via click and keyboard arrows', () => {
    const polishRoot = root.querySelector('#polish');
    const tabRaw = root.querySelector<HTMLButtonElement>('#tabRaw');
    const tabPol = root.querySelector<HTMLButtonElement>('#tabPolished');
    expect(polishRoot?.classList.contains('is-polished')).toBe(false);

    tabPol?.click();
    expect(polishRoot?.classList.contains('is-polished')).toBe(true);
    tabPol?.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowLeft', bubbles: true }));
    expect(polishRoot?.classList.contains('is-polished')).toBe(false);
    expect(tabRaw?.getAttribute('aria-selected')).toBe('true');
  });

  it('switches sine-wave highlights and Gemma semantic probes', () => {
    root.querySelector<HTMLButtonElement>('[data-hl-dot="1"]')?.click();
    expect(root.querySelector('#hlQuote')?.textContent).toBe(HIGHLIGHTS_COPY[1].quote.zh);

    root.querySelector<HTMLButtonElement>('.probe-pill[data-probe="cards-zh"]')?.click();
    expect(root.querySelector('#probeSemanticBox')?.textContent).toContain('阅读/Zettelkasten 与卡片盒笔记法.md');
  });

  it('copies the CI command and opens/closes mobile drawer', async () => {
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
    expect(copyBtn?.querySelector('span')?.textContent).toBe(GET_COPY.copiedLabel.zh);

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
