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

export function initWaveform(reg: LifecycleRegistry): void {
  const el = $<HTMLElement>('#eWave');
  if (!el) return;
  el.textContent = '';

  const bars: Array<{ b: HTMLElement; i: number }> = [];
  for (let i = 0; i < 42; i++) {
    const b = document.createElement('i');
    const dot = i < 7 || i > 34;
    if (dot) b.className = 'dot';
    el.appendChild(b);
    if (!dot) bars.push({ b, i });
  }

  const RM = prefersReducedMotion();
  reg.whileVisible(el, (t) => {
    if (RM) return;
    for (const { b, i } of bars) {
      const c = 1 - Math.abs(i - 20.5) / 14;
      const v =
        Math.abs(Math.sin(t * 3.0 + i * 0.55) * Math.cos(t * 1.6 + i * 0.24)) * 0.8 +
        Math.abs(Math.sin(t * 5.2 + i)) * 0.2;
      b.style.height = `${(6 + v * c * 42).toFixed(1)}px`;
    }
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
  if (!root || !text || !label || !mFill || !mVocab || !mWords || !seg || !thumb) return;

  const btns = $$<HTMLButtonElement>('button', seg);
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
    text.classList.add('measuring');
    spans.forEach((s) => {
      const swapped = s.classList.contains('is-swapped');
      s.classList.remove('is-swapped');
      let w = s.getBoundingClientRect().width;
      if (s.classList.contains('swap')) {
        s.classList.add('is-swapped');
        w = Math.max(w, s.getBoundingClientRect().width);
      }
      s.classList.toggle('is-swapped', swapped);
      s.style.setProperty('--w', `${Math.ceil(w + 6)}px`);
      if (s.classList.contains('add')) {
        s.style.setProperty('--w2', `${Math.ceil(w + 8)}px`);
      }
    });
    void text.offsetWidth;
    text.classList.remove('measuring');
  };

  let mode: 'raw' | 'polished' = 'raw';
  let auto = true;
  let timer = 0;
  let disposed = false;

  const animateCount = (el: HTMLElement, to: number) => {
    const from = Number(el.textContent) || 0;
    const t0 = performance.now();
    const run = (now: number) => {
      if (disposed) return;
      const k = clamp((now - t0) / 600, 0, 1);
      el.textContent = String(Math.round(lerp(from, to, easeIO(k))));
      if (k < 1) requestAnimationFrame(run);
    };
    requestAnimationFrame(run);
  };

  const setThumb = () => {
    const activeBtn = btns.find((b) => b.dataset.mode === mode) ?? btns[0];
    if (!activeBtn) return;
    thumb.style.width = `${activeBtn.offsetWidth}px`;
    thumb.style.transform = `translateX(${Math.max(0, activeBtn.offsetLeft - 5)}px)`;
  };

  const setMode = (m: 'raw' | 'polished') => {
    if (disposed) return;
    mode = m;
    btns.forEach((b) => b.setAttribute('aria-selected', String(b.dataset.mode === m)));
    setThumb();
    const pol = m === 'polished';
    root.classList.toggle('is-polished', pol);
    label.textContent = pol ? CRAFT_COPY.labelPolished[lang] : CRAFT_COPY.labelRaw[lang];
    spans.forEach((s, i) => {
      if (!s.classList.contains('swap')) return;
      window.setTimeout(() => {
        if (!disposed) s.classList.toggle('is-swapped', pol);
      }, pol ? 200 + i * 18 : 0);
    });
    animateCount(mFill, pol ? dropCount : 0);
    animateCount(mVocab, pol ? linkCount : 0);
    animateCount(mWords, pol ? polCount : rawCount);
  };

  const loop = () => {
    if (!auto || disposed) return;
    setMode('polished');
    timer = window.setTimeout(() => {
      if (!auto || disposed) return;
      setMode('raw');
      timer = window.setTimeout(loop, 2800);
    }, 4600);
  };

  btns.forEach((b) => {
    b.addEventListener('click', () => {
      auto = false;
      window.clearTimeout(timer);
      const next = b.dataset.mode === 'polished' ? 'polished' : 'raw';
      setMode(next);
    });
  });

  const boot = () => {
    if (disposed) return;
    measure();
    setThumb();
    mWords.textContent = String(rawCount);
    if (prefersReducedMotion()) {
      setMode('polished');
      return;
    }
    if (typeof IntersectionObserver !== 'undefined') {
      const io = new IntersectionObserver(
        ([entry]) => {
          if (entry?.isIntersecting) {
            io.disconnect();
            timer = window.setTimeout(loop, 1000);
          }
        },
        { threshold: 0.4 },
      );
      reg.observe(io, root);
    } else {
      timer = window.setTimeout(loop, 1000);
    }
  };

  if (document.fonts && document.fonts.ready) {
    document.fonts.ready.then(boot);
  } else {
    boot();
  }

  reg.listen(window, 'resize', () => {
    const prev = mode;
    root.classList.remove('is-polished');
    measure();
    setMode(prev);
  });

  reg.onCleanup(() => {
    disposed = true;
    window.clearTimeout(timer);
  });
}

export function initHorizontal(reg: LifecycleRegistry): void {
  const sec = $<HTMLElement>('#eH');
  const track = $<HTMLElement>('#eTrack');
  const prog = $<HTMLElement>('#eProg');
  if (!sec || !track || !prog) return;

  let dist = 0;
  let cur = 0;
  let enabled = true;
  const RM = prefersReducedMotion();

  const layout = () => {
    enabled = window.innerWidth > 860;
    if (!enabled) {
      sec.style.height = '';
      track.style.transform = '';
      return;
    }
    const parentW = track.parentElement?.clientWidth || window.innerWidth;
    dist = Math.max(0, track.scrollWidth - parentW);
    sec.style.height = `${dist + window.innerHeight}px`;
  };

  layout();
  reg.listen(window, 'resize', layout);
  reg.listen(window, 'load', layout);

  reg.whileVisible(sec, () => {
    if (!enabled) return;
    const r = sec.getBoundingClientRect();
    const max = Math.max(sec.offsetHeight - window.innerHeight, 1);
    const p = clamp(-r.top / max, 0, 1);
    cur = lerp(cur, p, RM ? 1 : 0.14);
    track.style.transform = `translate3d(${(-cur * dist).toFixed(1)}px, 0, 0)`;
    prog.style.transform = `scaleX(${cur.toFixed(4)})`;
  });

  // Animated stat counters
  const counters = $$<HTMLElement>('[data-count]');
  if (typeof IntersectionObserver !== 'undefined') {
    const io = new IntersectionObserver(
      (entries) => {
        entries.forEach((entry) => {
          if (!entry.isIntersecting) return;
          const el = entry.target as HTMLElement;
          const to = Number(el.dataset.count ?? '0');
          const t0 = performance.now();
          const tick = (now: number) => {
            const k = clamp((now - t0) / 1100, 0, 1);
            el.textContent = String(Math.round(to * easeIO(k)));
            if (k < 1) requestAnimationFrame(tick);
          };
          requestAnimationFrame(tick);
          io.unobserve(el);
        });
      },
      { threshold: 0.5 },
    );
    counters.forEach((c) => reg.observe(io, c));
  }
}
