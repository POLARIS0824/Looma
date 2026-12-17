import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { LoomaEdgeApp } from './app';

describe('Looma Edge Showcase', () => {
  let root: HTMLDivElement;
  let app: LoomaEdgeApp;

  beforeEach(() => {
    window.localStorage.clear();
    document.body.className = 'is-loading';
    root = document.createElement('div');
    document.body.appendChild(root);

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
  });

  it('renders all primary Edge-inspired chapters for Looma v0.4.0 in English by default', () => {
    expect(app.getLang()).toBe('en');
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
  });

  it('switches copy smoothly from English to Simplified Chinese and preserves chapter structure', () => {
    const langBtn = root.querySelector<HTMLButtonElement>('#langToggle');
    expect(langBtn).not.toBeNull();
    langBtn?.click();

    expect(app.getLang()).toBe('zh');
    expect(document.documentElement.lang).toBe('zh-CN');
    expect(root.querySelector('#gallery .ch__title')?.textContent).toContain('真正属于你的私密');
    expect(root.querySelector('#craft .polish__head')?.textContent).toContain('Markdown 源码');
  });

  it('switches Gemma semantic vs keyword probes interactively', () => {
    const kw = root.querySelector('#probeKeywordBox');
    const sem = root.querySelector('#probeSemanticBox');
    expect(kw?.textContent).toContain('0 exact keyword hits');
    expect(sem?.textContent).toContain('Cold brew.md');

    const zhCardBtn = root.querySelector<HTMLButtonElement>('.probe-pill[data-probe="cards-zh"]');
    expect(zhCardBtn).not.toBeNull();
    zhCardBtn?.click();

    expect(sem?.textContent).toContain('Reading/读书笔记.md');
    expect(sem?.textContent).toContain('Reading/Zettelkasten method.md');
  });

  it('toggles Craft Markdown source and Reading + Weave preview states', () => {
    const polishRoot = root.querySelector('#polish');
    const tabPol = root.querySelector<HTMLButtonElement>('#polish button[data-mode="polished"]');
    expect(polishRoot?.classList.contains('is-polished')).toBe(false);

    tabPol?.click();
    expect(polishRoot?.classList.contains('is-polished')).toBe(true);
    expect(root.querySelector('#polishLabel')?.textContent).toContain('core/markdown');
  });
});
