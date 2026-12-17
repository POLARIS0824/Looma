import {
  $,
  $$,
  hasFinePointer,
  lerp,
  LifecycleRegistry,
  mouse,
  prefersReducedMotion,
} from '../core/runtime';

let preloaderFinished = false;

export function runPreloader(reg: LifecycleRegistry): void {
  const pct = $<HTMLElement>('#loaderPct');
  const bar = $<HTMLElement>('#loaderBar');
  if (preloaderFinished || !pct || !bar || typeof requestAnimationFrame === 'undefined') {
    document.body.classList.remove('is-loading');
    document.body.classList.add('is-loaded');
    return;
  }

  const start = performance.now();
  const minDur = prefersReducedMotion() ? 0 : 950;
  let ready = false;
  let shown = 0;
  let cancelled = false;
  let rafId = 0;
  let timerId = 0;

  if (document.fonts && document.fonts.ready) {
    document.fonts.ready.then(() => {
      if (!cancelled) ready = true;
    });
  } else {
    ready = true;
  }
  timerId = window.setTimeout(() => {
    ready = true;
  }, 1800);

  const step = (now: number) => {
    if (cancelled || typeof requestAnimationFrame === 'undefined') return;
    const t = Math.min(1, Math.max(0, (now - start) / Math.max(minDur, 1)));
    const target = ready ? t : Math.min(t, 0.84);
    shown = lerp(shown, target, 0.2);
    if (ready && t >= 1 && shown > 0.985) shown = 1;
    pct.textContent = String(Math.round(shown * 100));
    bar.style.transform = `scaleX(${shown})`;
    if (shown >= 1) {
      preloaderFinished = true;
      document.body.classList.remove('is-loading');
      document.body.classList.add('is-loaded');
      document.dispatchEvent(new Event('app:loaded'));
      return;
    }
    rafId = requestAnimationFrame(step);
  };
  rafId = requestAnimationFrame(step);

  reg.onCleanup(() => {
    cancelled = true;
    window.clearTimeout(timerId);
    if (rafId && typeof cancelAnimationFrame === 'function') {
      cancelAnimationFrame(rafId);
    }
  });
}

export function initThemesAndNav(reg: LifecycleRegistry): void {
  const secs = $$<HTMLElement>('[data-bg]');
  const links = $$<HTMLAnchorElement>('.nav__links a, .mobile-drawer a');
  const nav = $<HTMLElement>('#nav');
  const metaTheme = $<HTMLMetaElement>('meta[name="theme-color"]');

  let cur: HTMLElement | null = null;
  let rafPending = false;
  let lastY = window.scrollY;

  const updateTheme = () => {
    rafPending = false;
    const center = window.innerHeight * 0.5;
    let found = secs[0];
    for (const s of secs) {
      const r = s.getBoundingClientRect();
      if (r.top <= center && r.bottom > center) {
        found = s;
        break;
      }
    }
    if (found && found !== cur) {
      cur = found;
      const bg = found.dataset.bg ?? '#0a0b0d';
      const theme = found.dataset.theme ?? 'dark';
      document.body.style.backgroundColor = bg;
      document.body.dataset.theme = theme;
      if (metaTheme) metaTheme.content = bg;
      links.forEach((a) => a.classList.toggle('is-active', a.dataset.nav === found.id));
    }

    if (nav) {
      const y = window.scrollY;
      const hiding = y > 220 && y > lastY + 8;
      const showing = y < 120 || y < lastY - 6;
      if (hiding) nav.classList.add('is-hidden');
      else if (showing) nav.classList.remove('is-hidden');
      lastY = y;
    }
  };

  reg.listen(
    window,
    'scroll',
    () => {
      if (!rafPending) {
        rafPending = true;
        requestAnimationFrame(updateTheme);
      }
    },
    { passive: true },
  );
  reg.listen(window, 'resize', updateTheme);
  updateTheme();

  // Mobile nav toggle
  const menuBtn = $<HTMLButtonElement>('#navMenuBtn');
  const drawer = $<HTMLElement>('#mobileDrawer');
  if (menuBtn && drawer) {
    menuBtn.addEventListener('click', () => {
      const open = drawer.classList.toggle('is-open');
      menuBtn.setAttribute('aria-expanded', String(open));
    });
    drawer.querySelectorAll('a').forEach((link) => {
      link.addEventListener('click', () => {
        drawer.classList.remove('is-open');
        menuBtn.setAttribute('aria-expanded', 'false');
      });
    });
  }
}

export function initCursor(reg: LifecycleRegistry): void {
  const cur = $<HTMLElement>('.cursor');
  if (!cur || !hasFinePointer() || prefersReducedMotion()) return;

  let x = mouse.x;
  let y = mouse.y;
  let loopRunning = false;

  const tick = () => {
    x = lerp(x, mouse.x, 0.24);
    y = lerp(y, mouse.y, 0.24);
    cur.style.transform = `translate3d(${x.toFixed(1)}px, ${y.toFixed(1)}px, 0)`;
    if (loopRunning) requestAnimationFrame(tick);
  };

  reg.listen(
    window,
    'pointermove',
    (e) => {
      cur.classList.add('is-on');
      const target = e.target as Element | null;
      const interactive = target?.closest('a, button, summary, .probe-pill, .g-body');
      cur.classList.toggle('is-link', Boolean(interactive));
      if (!loopRunning) {
        loopRunning = true;
        requestAnimationFrame(tick);
      }
    },
    { passive: true },
  );

  reg.onCleanup(() => {
    loopRunning = false;
  });
}

export function initMagnetic(): void {
  if (!hasFinePointer() || prefersReducedMotion()) return;
  $$<HTMLElement>('.btn, .nav__cta, .app-chip').forEach((btn) => {
    btn.addEventListener('pointermove', (e) => {
      const r = btn.getBoundingClientRect();
      const dx = (e.clientX - (r.left + r.width / 2)) * 0.16;
      const dy = (e.clientY - (r.top + r.height / 2)) * 0.18;
      btn.style.transform = `translate3d(${dx.toFixed(1)}px, ${dy.toFixed(1)}px, 0)`;
    });
    btn.addEventListener('pointerleave', () => {
      btn.style.transform = '';
    });
  });
}

export function initFooterWord(reg: LifecycleRegistry): void {
  const host = $<HTMLElement>('#footBig');
  if (!host) return;
  const text = host.textContent?.trim() ?? '';
  host.textContent = '';
  const spans: HTMLSpanElement[] = [];
  for (const ch of text) {
    const s = document.createElement('span');
    s.className = 'fl';
    s.textContent = ch === ' ' ? '\u00a0' : ch;
    host.appendChild(s);
    spans.push(s);
  }
  if (!hasFinePointer() || prefersReducedMotion()) return;
  reg.whileVisible(host, () => {
    spans.forEach((s) => {
      const r = s.getBoundingClientRect();
      const d = Math.hypot(mouse.x - (r.left + r.width / 2), mouse.y - (r.top + r.height / 2));
      const a = Math.max(0.14, 1 - d / 260);
      s.style.color = `rgba(255, 255, 255, ${a.toFixed(2)})`;
    });
  });
}
