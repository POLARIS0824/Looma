import {
  $,
  $$,
  clamp,
  easeIO,
  lerp,
  LifecycleRegistry,
  prefersReducedMotion,
} from '../core/runtime';
import { CraftToken, Lang, CRAFT_COPY } from '../data/content';
import { bindResizeAndLoad, lerpRate, watchReducedMotion } from './motion';

export function initWaveform(reg: LifecycleRegistry): void {
  const el = $<HTMLElement>('#eWave');
  if (!el) return;
  el.textContent = '';

  const bars: Array<{ b: HTMLElement; i: number }> = [];
  for (let i = 0; i < 42; i++) {
    const b = document.createElement('i');
    const dot = i < 7 || i > 34;
    if (dot) {
      b.className = 'dot';
    } else {
      b.style.height = '46px';
      b.style.transformOrigin = 'center';
      bars.push({ b, i });
    }
    el.appendChild(b);
  }

  const renderStatic = () => {
    for (const { b, i } of bars) {
      const env = Math.max(0, 1 - Math.abs(i - 20.5) / 14);
      const ripple = 0.58 + 0.42 * Math.cos((i - 20.5) * 0.52);
      const scale = clamp((6 + env * ripple * 38) / 46, 0.13, 1);
      b.style.transform = `scaleY(${scale.toFixed(3)})`;
    }
  };

  const renderDynamic = (t: number) => {
    for (const { b, i } of bars) {
      const c = 1 - Math.abs(i - 20.5) / 14;
      const v =
        Math.abs(Math.sin(t * 3.0 + i * 0.55) * Math.cos(t * 1.6 + i * 0.24)) * 0.8 +
        Math.abs(Math.sin(t * 5.2 + i)) * 0.2;
      const scale = clamp((6 + v * c * 40) / 46, 0.13, 1);
      b.style.transform = `scaleY(${scale.toFixed(3)})`;
    }
  };

  let RM = watchReducedMotion(reg, (next) => {
    RM = next;
    if (RM) renderStatic();
  });

  renderStatic();

  reg.whileVisible(el, (t) => {
    if (RM) return;
    renderDynamic(t);
  });
}

export function initPolishDemo(lang: Lang, reg: LifecycleRegistry): void {
  const root = $<HTMLElement>('#polish');
  const text = $<HTMLElement>('#polishText');
  const label = $<HTMLElement>('#polishLabel');
  const mFill = $<HTMLElement>('#mFill');
  const mVocab = $<HTMLElement>('#mVocab');
  const mWords = $<HTMLElement>('#mWords');
  const seg = $<HTMLElement>('#polish .seg');
  const thumb = $<HTMLElement>('#polish .seg__thumb');
  const panel = $<HTMLElement>('#polishPanel') ?? $<HTMLElement>('#polish .polish__card');
  if (!root || !text || !label || !mFill || !mVocab || !mWords || !seg || !thumb) return;

  const btns = $$<HTMLButtonElement>('button', seg);
  btns.forEach((b) => {
    if (!b.id) {
      b.id = b.dataset.mode === 'polished' ? 'tabPolished' : 'tabRaw';
    }
  });

  const tokens: CraftToken[] = lang === 'zh' ? CRAFT_COPY.tokensZh : CRAFT_COPY.tokensEn;
  text.textContent = '';

  const rawCount = tokens.filter((x) => x.raw).length;
  const polCount = tokens.filter((x) => x.kind !== 'drop').length;
  const dropCount = tokens.filter((x) => x.kind === 'drop').length;
  const linkCount = tokens.filter((x) => x.kind === 'vocab' || x.kind === 'add').length;

  const spans = tokens.map((tok) => {
    const s = document.createElement('span');
    const clsMap: Record<CraftToken['kind'], string> = {
      keep: '',
      drop: ' drop',
      swap: ' swap',
      vocab: ' swap vocab',
      add: ' add',
    };
    s.className = `tk${clsMap[tok.kind]}`;
    if (tok.kind === 'swap' || tok.kind === 'vocab') {
      const orig = document.createElement('span');
      orig.className = 'orig';
      orig.textContent = tok.raw ?? '';
      const alt = document.createElement('span');
      alt.className = 'alt';
      alt.textContent = tok.polished ?? '';
      s.append(orig, alt);
    } else {
      s.textContent = tok.raw ?? tok.polished ?? '';
    }
    text.appendChild(s);
    return s;
  });

  const measure = () => {
    const hadPolished = root.classList.contains('is-polished');
    text.classList.add('measuring');
    root.classList.add('is-polished');
    spans.forEach((s) => {
      const swapped = s.classList.contains('is-swapped');
      const prevWeight = s.style.fontWeight;
      const isWeighted = s.classList.contains('add') || s.classList.contains('vocab');
      if (isWeighted) s.style.fontWeight = '600';

      s.classList.remove('is-swapped');
      const origEl = s.querySelector<HTMLElement>('.orig');
      const altEl = s.querySelector<HTMLElement>('.alt');
      const origW = origEl ? origEl.getBoundingClientRect().width : s.getBoundingClientRect().width;
      let altW = origW;
      if (s.classList.contains('swap')) {
        s.classList.add('is-swapped');
        altW = altEl ? altEl.getBoundingClientRect().width : s.getBoundingClientRect().width;
      }

      s.classList.toggle('is-swapped', swapped);
      s.style.fontWeight = prevWeight;
      const padExtra = s.classList.contains('vocab') ? 16 : 4;
      s.style.setProperty('--w-orig', `${Math.ceil(origW + 4)}px`);
      s.style.setProperty('--w-alt', `${Math.ceil(altW + padExtra)}px`);
      s.style.setProperty('--w', `${Math.ceil(Math.max(origW, altW) + padExtra)}px`);
      if (s.classList.contains('add')) {
        s.style.setProperty('--w2', `${Math.ceil(origW + padExtra)}px`);
      }
    });
    void text.offsetWidth;
    root.classList.toggle('is-polished', hadPolished);
    text.classList.remove('measuring');
  };

  let mode: 'raw' | 'polished' = 'raw';
  let auto = true;
  let userInteracted = false;
  let timer = 0;
  let resizeTimer = 0;
  let disposed = false;
  const swapTimers = new Set<number>();
  const countRafs = new Map<HTMLElement, number>();

  const clearSwapTimers = () => {
    swapTimers.forEach((id) => window.clearTimeout(id));
    swapTimers.clear();
  };

  const clearCountRafs = () => {
    countRafs.forEach((id) => {
      if (typeof cancelAnimationFrame === 'function') cancelAnimationFrame(id);
    });
    countRafs.clear();
  };

  const animateCount = (el: HTMLElement, to: number, immediate = false) => {
    const prev = countRafs.get(el);
    if (prev && typeof cancelAnimationFrame === 'function') {
      cancelAnimationFrame(prev);
      countRafs.delete(el);
    }
    if (immediate || prefersReducedMotion() || typeof requestAnimationFrame === 'undefined') {
      el.textContent = String(to);
      return;
    }
    const from = Number(el.textContent) || 0;
    const t0 = performance.now();
    const run = (now: number) => {
      if (disposed) return;
      const k = clamp((now - t0) / 600, 0, 1);
      el.textContent = String(Math.round(lerp(from, to, easeIO(k))));
      if (k < 1) {
        const nextId = requestAnimationFrame(run);
        countRafs.set(el, nextId);
      } else {
        countRafs.delete(el);
      }
    };
    const id = requestAnimationFrame(run);
    countRafs.set(el, id);
  };

  const setThumb = () => {
    const activeBtn = btns.find((b) => b.dataset.mode === mode) ?? btns[0];
    if (!activeBtn) return;
    thumb.style.width = `${activeBtn.offsetWidth}px`;
    thumb.style.transform = `translateX(${Math.max(0, activeBtn.offsetLeft - 5)}px)`;
  };

  const setMode = (m: 'raw' | 'polished', immediate = false) => {
    if (disposed) return;
    clearSwapTimers();
    mode = m;
    const activeBtn = btns.find((b) => b.dataset.mode === m) ?? btns[0];
    btns.forEach((b) => b.setAttribute('aria-selected', String(b.dataset.mode === m)));
    if (panel && activeBtn?.id) {
      panel.setAttribute('aria-labelledby', activeBtn.id);
    }
    setThumb();
    const pol = m === 'polished';
    root.classList.toggle('is-polished', pol);
    label.textContent = pol ? CRAFT_COPY.labelPolished[lang] : CRAFT_COPY.labelRaw[lang];

    const instantSwap = !pol || immediate || prefersReducedMotion();
    spans.forEach((s, i) => {
      if (!s.classList.contains('swap')) return;
      if (instantSwap) {
        s.classList.toggle('is-swapped', pol);
      } else {
        const id = window.setTimeout(() => {
          swapTimers.delete(id);
          if (!disposed) s.classList.toggle('is-swapped', true);
        }, 200 + i * 18);
        swapTimers.add(id);
      }
    });
    animateCount(mFill, pol ? dropCount : 0, immediate);
    animateCount(mVocab, pol ? linkCount : 0, immediate);
    animateCount(mWords, pol ? polCount : rawCount, immediate);
  };

  const loop = () => {
    if (!auto || disposed || userInteracted || prefersReducedMotion()) return;
    setMode('polished');
    timer = window.setTimeout(() => {
      if (!auto || disposed || userInteracted) return;
      setMode('raw');
      timer = window.setTimeout(loop, 2800);
    }, 4600);
  };

  const activateTab = (b: HTMLButtonElement, focus = false) => {
    userInteracted = true;
    auto = false;
    window.clearTimeout(timer);
    if (focus) b.focus();
    const next = b.dataset.mode === 'polished' ? 'polished' : 'raw';
    setMode(next);
  };

  btns.forEach((b, idx) => {
    reg.listen(b, 'click', () => activateTab(b));
    reg.listen(b, 'keydown', (e) => {
      if (!(e instanceof KeyboardEvent)) return;
      if (e.key === 'ArrowRight' || e.key === 'ArrowLeft') {
        e.preventDefault();
        const dir = e.key === 'ArrowRight' ? 1 : -1;
        const nextIdx = (idx + dir + btns.length) % btns.length;
        activateTab(btns[nextIdx], true);
      } else if (e.key === 'Home') {
        e.preventDefault();
        activateTab(btns[0], true);
      } else if (e.key === 'End') {
        e.preventDefault();
        activateTab(btns[btns.length - 1], true);
      }
    });
  });

  measure();
  setThumb();
  mWords.textContent = String(rawCount);

  const boot = () => {
    if (disposed) return;
    measure();
    setThumb();
    if (userInteracted) return;
    if (prefersReducedMotion()) {
      setMode('polished', true);
      return;
    }
    if (typeof IntersectionObserver !== 'undefined') {
      const io = new IntersectionObserver(
        ([entry]) => {
          if (entry?.isIntersecting) {
            io.disconnect();
            if (!userInteracted && !disposed) {
              timer = window.setTimeout(loop, 450);
            }
          }
        },
        { threshold: 0.15 },
      );
      reg.observe(io, root);
    } else {
      timer = window.setTimeout(loop, 450);
    }
  };

  if (document.fonts && document.fonts.ready) {
    document.fonts.ready.then(boot);
  } else {
    boot();
  }

  reg.listen(document, 'app:loaded', () => {
    if (!disposed) {
      measure();
      setThumb();
    }
  });

  reg.listen(window, 'resize', () => {
    window.clearTimeout(resizeTimer);
    resizeTimer = window.setTimeout(() => {
      if (!disposed) {
        measure();
        setThumb();
      }
    }, 120);
  });

  reg.onCleanup(() => {
    disposed = true;
    window.clearTimeout(timer);
    window.clearTimeout(resizeTimer);
    clearSwapTimers();
    clearCountRafs();
  });
}

export function initHorizontal(reg: LifecycleRegistry): void {
  const sec = $<HTMLElement>('#eH');
  const track = $<HTMLElement>('#eTrack');
  const prog = $<HTMLElement>('#eProg');
  if (!sec || !track || !prog) return;

  const sticky = $<HTMLElement>('.e-h__sticky', sec);
  let dist = 0;
  let maxScroll = 1;
  let cur = 0;
  let enabled = true;
  let snapped = false;
  let disposed = false;

  const computeTarget = () => {
    const r = sec.getBoundingClientRect();
    return clamp(-r.top / maxScroll, 0, 1);
  };

  const applyDesktopTransform = (val: number) => {
    track.style.transform = `translate3d(${(-val * dist).toFixed(1)}px, 0, 0)`;
    prog.style.transform = `scaleX(${val.toFixed(4)})`;
  };

  const updateMobileProgress = () => {
    if (enabled) return;
    if (!sticky) {
      prog.style.transform = '';
      return;
    }
    const maxLeft = Math.max(0, sticky.scrollWidth - sticky.clientWidth);
    const p = maxLeft > 0 ? clamp(sticky.scrollLeft / maxLeft, 0, 1) : 0;
    prog.style.transform = p > 0 ? `scaleX(${p.toFixed(4)})` : '';
  };

  let RM = watchReducedMotion(reg, (next) => {
    RM = next;
    if (RM && enabled) {
      cur = computeTarget();
      applyDesktopTransform(cur);
    }
  });

  const layout = () => {
    if (disposed) return;
    enabled = window.innerWidth > 860;
    if (!enabled) {
      sec.style.height = '';
      track.style.transform = '';
      updateMobileProgress();
      return;
    }
    const stickyH = sticky?.clientHeight || window.innerHeight || 1;
    const parentW = track.parentElement?.clientWidth || window.innerWidth;
    dist = Math.max(0, track.scrollWidth - parentW);
    sec.style.height = `${dist + stickyH}px`;
    maxScroll = Math.max(sec.offsetHeight - stickyH, 1);
    cur = computeTarget();
    applyDesktopTransform(cur);
  };

  layout();
  bindResizeAndLoad(reg, track, layout);
  reg.listen(window, 'load', layout);
  if (document.fonts && document.fonts.ready) {
    document.fonts.ready.then(layout);
  }
  if (sticky) {
    reg.listen(sticky, 'scroll', updateMobileProgress, { passive: true });
  }

  if (typeof IntersectionObserver !== 'undefined') {
    const io = new IntersectionObserver(
      ([entry]) => {
        if (!enabled) return;
        const p = computeTarget();
        if (entry?.isIntersecting) {
          if (!snapped) {
            snapped = true;
            cur = p;
            applyDesktopTransform(cur);
          }
        } else {
          // Snap cleanly when leaving so progress never freezes mid-track.
          snapped = false;
          cur = p;
          applyDesktopTransform(cur);
        }
      },
      { rootMargin: '120px' },
    );
    io.observe(sec);
    reg.onCleanup(() => io.disconnect());
  }

  reg.whileVisible(sec, (_, dt) => {
    if (!enabled) return;
    const p = computeTarget();
    if (RM) {
      if (Math.abs(p - cur) > 0.0005) {
        cur = p;
        applyDesktopTransform(cur);
      }
      return;
    }
    if (!snapped) {
      snapped = true;
      cur = p;
    } else {
      cur = lerpRate(cur, p, 10, dt);
      if (Math.abs(p - cur) < 0.0008) cur = p;
    }
    applyDesktopTransform(cur);
  });

  // Animated stat counters
  const counters = $$<HTMLElement>('[data-count]');
  const countRafs = new Set<number>();

  if (counters.length) {
    if (RM) {
      counters.forEach((el) => {
        el.textContent = String(Number(el.dataset.count ?? '0'));
      });
    } else if (typeof IntersectionObserver !== 'undefined') {
      const io = new IntersectionObserver(
        (entries) => {
          entries.forEach((entry) => {
            if (!entry.isIntersecting) return;
            const el = entry.target;
            if (!(el instanceof HTMLElement)) return;
            const to = Number(el.dataset.count ?? '0');
            if (RM || typeof requestAnimationFrame === 'undefined') {
              el.textContent = String(to);
              io.unobserve(el);
              return;
            }
            const t0 = performance.now();
            const tick = (now: number) => {
              if (disposed) return;
              const k = clamp((now - t0) / 1100, 0, 1);
              el.textContent = String(Math.round(to * easeIO(k)));
              if (k < 1) {
                const nextId = requestAnimationFrame(tick);
                countRafs.add(nextId);
              }
            };
            const id = requestAnimationFrame(tick);
            countRafs.add(id);
            io.unobserve(el);
          });
        },
        { threshold: 0.1 },
      );
      counters.forEach((c) => reg.observe(io, c));
    }
  }

  reg.onCleanup(() => {
    disposed = true;
    countRafs.forEach((id) => {
      if (typeof cancelAnimationFrame === 'function') cancelAnimationFrame(id);
    });
    countRafs.clear();
    sec.style.height = '';
    track.style.transform = '';
    prog.style.transform = '';
  });
}
