import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { LoomaEdgeApp } from './app';

describe('Looma v0.5.0 Defense Showcase', () => {
  let root: HTMLDivElement;
  let app: LoomaEdgeApp;

  beforeEach(() => {
    window.localStorage?.clear();
    document.body.className = 'is-loading';
    root = document.createElement('div');
    document.body.appendChild(root);

    window.requestAnimationFrame = ((cb: FrameRequestCallback) => {
      return window.setTimeout(() => cb(performance.now()), 0);
    }) as typeof window.requestAnimationFrame;
    window.cancelAnimationFrame = (id) => window.clearTimeout(id);
    window.scrollTo = vi.fn();
    HTMLCanvasElement.prototype.getContext = (() => null) as unknown as typeof HTMLCanvasElement.prototype.getContext;
    HTMLMediaElement.prototype.load = vi.fn();
    HTMLMediaElement.prototype.play = vi.fn(() => Promise.resolve());
    HTMLMediaElement.prototype.pause = vi.fn();

    app = new LoomaEdgeApp(root, 'zh');
    app.mount();
  });

  afterEach(() => {
    app?.destroy();
    root.remove();
  });

  it('renders all v0.5.0 defense chapters, 3 reels, and 17x2 screenshot marquee in Chinese by default', () => {
    expect(app.getLang()).toBe('zh');
    expect(document.documentElement.lang).toBe('zh-CN');
    expect(root.querySelector('#top')).not.toBeNull();
    expect(root.querySelector('#why')).not.toBeNull();
    expect(root.querySelector('#gallery')).not.toBeNull();
    expect(root.querySelector('#craft')).not.toBeNull();
    expect(root.querySelector('#agent')).not.toBeNull();
    expect(root.querySelector('#weave')).not.toBeNull();
    expect(root.querySelector('#gemma')).not.toBeNull();
    expect(root.querySelector('#evolution')).not.toBeNull();
    expect(root.querySelector('#get')).not.toBeNull();
    expect(root.querySelector('#faq')).not.toBeNull();
    expect(root.querySelectorAll('.g-reel-btn').length).toBe(3);
    expect(root.querySelectorAll('.phone-card').length).toBe(34);
    expect(root.querySelectorAll('.chapter-rail a').length).toBe(11);
  });

  it('switches copy smoothly from Simplified Chinese to English while preserving defense modules', () => {
    const langBtn = root.querySelector<HTMLButtonElement>('#langToggle');
    expect(langBtn).not.toBeNull();
    langBtn?.click();

    expect(app.getLang()).toBe('en');
    expect(document.documentElement.lang).toBe('en');
    expect(root.querySelector('#agent .ch__title')?.textContent).toContain('Read-only by design');
    expect(root.querySelector('#evolution .evo-head h2')?.textContent).toContain('verified by gates');
  });

  it('switches between the 3 real device recordings and updates chapters', () => {
    const reelBtns = root.querySelectorAll<HTMLButtonElement>('.g-reel-btn');
    expect(root.querySelector('#gVideoTitle')?.textContent).toContain('架构总览');

    reelBtns[2]?.click();
    expect(root.querySelector('#gVideoTitle')?.textContent).toContain('19 次工具调用');
    expect(root.querySelectorAll('#gVideoChapters .g-chapter-btn').length).toBe(6);
  });

  it('replays the ADK defense-brief tool-call trace interactively', () => {
    const resetBtn = root.querySelector<HTMLButtonElement>('#traceResetBtn');
    const nextBtn = root.querySelector<HTMLButtonElement>('#traceNextBtn');
    const allBtn = root.querySelector<HTMLButtonElement>('#traceAllBtn');
    const body = root.querySelector('#traceOutputBody');

    expect(body?.textContent).toContain('LOOMA-DEFENSE-050');
    resetBtn?.click();
    expect(body?.textContent).not.toContain('LOOMA-DEFENSE-050');

    nextBtn?.click();
    expect(body?.textContent).toContain('load_skill');

    allBtn?.click();
    expect(body?.textContent).toContain('LOOMA-DEFENSE-050');
    expect(body?.textContent).toContain('1e4724b');
  });

  it('switches SyncPlanner scenarios and Architecture layer inspector', () => {
    const syncTabs = root.querySelectorAll<HTMLButtonElement>('.sync-tab');
    expect(root.querySelector('#syncSimGrid')?.textContent).toContain('15 个文件');
    syncTabs[2]?.click();
    expect(root.querySelector('#syncSimGrid')?.textContent).toContain('conflicted copy');

    const coreBtn = root.querySelector<HTMLButtonElement>('.arch-layer[data-layer="core"]');
    coreBtn?.click();
    expect(root.querySelector('#archDetail')?.textContent).toContain('core/markdown/');
    expect(root.querySelector('#archDetail')?.textContent).toContain('android.*');
  });

  it('switches Gemma semantic vs keyword probes and Craft Markdown morph states', () => {
    const kw = root.querySelector('#probeKeywordBox');
    const sem = root.querySelector('#probeSemanticBox');
    expect(kw?.textContent).toContain('0 条结果');
    expect(sem?.textContent).toContain('冷萃咖啡.md');

    const zhBtn = root.querySelector<HTMLButtonElement>('.probe-pill[data-probe="cards-zh"]');
    zhBtn?.click();
    expect(kw?.textContent).toContain('Zettelkasten');
    expect(sem?.textContent).toContain('技术阅读书单.md');

    const polishRoot = root.querySelector('#polish');
    const tabPol = root.querySelector<HTMLButtonElement>('#polish button[data-mode="polished"]');
    expect(polishRoot?.classList.contains('is-polished')).toBe(false);
    tabPol?.click();
    expect(polishRoot?.classList.contains('is-polished')).toBe(true);
  });
});
