import {
  $,
  $$,
  clamp,
  hasFinePointer,
  LifecycleRegistry,
  prefersReducedMotion,
} from '../core/runtime';
import {
  bindResizeAndLoad,
  lerpRate,
  listenWithReg,
  readPointerEvent,
  watchReducedMotion,
} from './motion';

export function runPreloader(reg: LifecycleRegistry): void {
  const pct = $<HTMLElement>('#loaderPct');
  const bar = $<HTMLElement>('#loaderBar');
  let finished = false;
  let cancelled = false;
  let rafId = 0;
  let timerId = 0;

  const complete = () => {
    if (finished || cancelled) return;
    finished = true;
    if (pct) pct.textContent = '100';
    if (bar) bar.style.transform = 'scaleX(1)';
    document.body.classList.remove('is-loading');
    document.body.classList.add('is-loaded');
    document.dispatchEvent(new Event('app:loaded'));
  };

  if (!pct || !bar || prefersReducedMotion() || typeof requestAnimationFrame === 'undefined') {
    complete();
    return;
  }

  const start = performance.now();
  const minDur = 420;
  let ready = false;
  let shown = 0;
  let lastNow = start;

  if (document.fonts && document.fonts.ready) {
    document.fonts.ready.then(() => {
      if (!cancelled) ready = true;
    });
  } else {
    ready = true;
  }

  timerId = window.setTimeout(() => {
    ready = true;
  }, 1200);

  const step = (now: number) => {
    if (cancelled || typeof requestAnimationFrame === 'undefined') return;
    const dt = Math.min(48, Math.max(0, now - lastNow)) / 1000;
    lastNow = now;
    const t = Math.min(1, Math.max(0, (now - start) / minDur));
    const target = ready ? t : Math.min(t, 0.84);
    shown = lerpRate(shown, target, 13.5, dt);
    if (ready && t >= 1 && shown > 0.985) shown = 1;
    pct.textContent = String(Math.round(shown * 100));
    bar.style.transform = `scaleX(${shown})`;
    if (shown >= 1) {
      complete();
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
      rafId = 0;
    }
  });
}

export function initThemesAndNav(reg: LifecycleRegistry): void {
  const secs = $$<HTMLElement>('[data-bg]');
  const links = $$<HTMLAnchorElement>('.nav__links a, .mobile-drawer a');
  const nav = $<HTMLElement>('#nav');
  const metaTheme = $<HTMLMetaElement>('meta[name="theme-color"]');
  const menuBtn = $<HTMLButtonElement>('#navMenuBtn');
  const drawer = $<HTMLElement>('#mobileDrawer');

  const closeDrawer = () => {
    if (!drawer || !menuBtn) return;
    if (drawer.classList.contains('is-open')) {
      drawer.classList.remove('is-open');
      menuBtn.setAttribute('aria-expanded', 'false');
    }
  };

  let cur: HTMLElement | null = null;
  let curNavTheme = '';
  let scrollRafId = 0;
  let prevY = Math.max(0, window.scrollY);
  let anchorY = prevY;
  let scrollDir: 1 | -1 | 0 = 0;

  const sectionAtY = (yPos: number): HTMLElement | undefined => {
    for (const s of secs) {
      const r = s.getBoundingClientRect();
      if (r.top <= yPos && r.bottom > yPos) return s;
    }
    if (!secs.length) return undefined;
    return secs[0].getBoundingClientRect().top > yPos ? secs[0] : secs[secs.length - 1];
  };

  const updateTheme = () => {
    const probeY = Math.min(window.innerHeight * 0.34, 280);
    const found = sectionAtY(probeY);

    if (found && found !== cur) {
      cur = found;
      const bg = found.dataset.bg ?? '#ffffff';
      const theme = found.dataset.theme ?? 'light';
      document.body.style.backgroundColor = bg;
      document.body.dataset.theme = theme;
      if (metaTheme) metaTheme.content = bg;
      links.forEach((a) => a.classList.toggle('is-active', a.dataset.nav === found.id));
    }

    if (nav) {
      const navSec = sectionAtY(36);
      const navTheme = navSec?.dataset.theme ?? 'light';
      if (navTheme !== curNavTheme) {
        curNavTheme = navTheme;
        nav.dataset.theme = navTheme;
      }
    }

    if (nav) {
      const y = Math.max(0, window.scrollY);
      if (y < 120) {
        nav.classList.remove('is-hidden');
        anchorY = y;
        scrollDir = 0;
        prevY = y;
      } else {
        const delta = y - prevY;
        if (delta > 0.5) {
          if (scrollDir !== 1) {
            scrollDir = 1;
            anchorY = prevY;
          }
          if (y > 220 && y - anchorY > 18) {
            nav.classList.add('is-hidden');
            closeDrawer();
            anchorY = y;
          }
        } else if (delta < -0.5) {
          if (scrollDir !== -1) {
            scrollDir = -1;
            anchorY = prevY;
          }
          if (anchorY - y > 14) {
            nav.classList.remove('is-hidden');
            anchorY = y;
          }
        }
        prevY = y;
      }
    }
  };

  reg.listen(
    window,
    'scroll',
    () => {
      if (!scrollRafId && typeof requestAnimationFrame !== 'undefined') {
        scrollRafId = requestAnimationFrame(() => {
          scrollRafId = 0;
          updateTheme();
        });
      }
    },
    { passive: true },
  );

  const onResize = () => {
    if (window.innerWidth > 1120) closeDrawer();
    updateTheme();
  };
  reg.listen(window, 'resize', onResize);
  reg.listen(document, 'app:loaded', updateTheme);
  updateTheme();

  if (menuBtn && drawer) {
    reg.listen(menuBtn, 'click', () => {
      const open = drawer.classList.toggle('is-open');
      menuBtn.setAttribute('aria-expanded', String(open));
    });
    drawer.querySelectorAll('a').forEach((link) => {
      reg.listen(link, 'click', closeDrawer);
    });
    reg.listen(document, 'keydown', (e) => {
      if (e instanceof KeyboardEvent && e.key === 'Escape' && drawer.classList.contains('is-open')) {
        closeDrawer();
        menuBtn.focus();
      }
    });
    reg.listen(document, 'pointerdown', (e) => {
      if (!drawer.classList.contains('is-open')) return;
      const t = e.target;
      if (t instanceof Node && !drawer.contains(t) && !menuBtn.contains(t)) {
        closeDrawer();
      }
    });
  }

  reg.onCleanup(() => {
    if (scrollRafId && typeof cancelAnimationFrame === 'function') {
      cancelAnimationFrame(scrollRafId);
      scrollRafId = 0;
    }
    closeDrawer();
  });
}

export function initCursor(reg: LifecycleRegistry): void {
  const cur = $<HTMLElement>('.cursor');
  if (!cur || !hasFinePointer()) return;

  let x = 0;
  let y = 0;
  let targetX = 0;
  let targetY = 0;
  let initialized = false;
  let rafId = 0;
  let lastTime = 0;
  let disposed = false;

  const stopLoop = () => {
    if (rafId && typeof cancelAnimationFrame === 'function') {
      cancelAnimationFrame(rafId);
      rafId = 0;
    }
  };

  const hideCursor = () => {
    initialized = false;
    stopLoop();
    cur.classList.remove('is-on', 'is-link');
  };

  let reduced = watchReducedMotion(reg, (next) => {
    reduced = next;
    if (reduced) hideCursor();
  });
  if (reduced) return;

  const tick = (now: number) => {
    rafId = 0;
    if (disposed || reduced) return;
    const dt = Math.min(48, Math.max(0, now - lastTime)) / 1000;
    lastTime = now;
    x = lerpRate(x, targetX, 16, dt);
    y = lerpRate(y, targetY, 16, dt);
    if (Math.hypot(targetX - x, targetY - y) < 0.25) {
      x = targetX;
      y = targetY;
      cur.style.transform = `translate3d(${x.toFixed(1)}px, ${y.toFixed(1)}px, 0)`;
      return;
    }
    cur.style.transform = `translate3d(${x.toFixed(1)}px, ${y.toFixed(1)}px, 0)`;
    if (typeof requestAnimationFrame !== 'undefined') {
      rafId = requestAnimationFrame(tick);
    }
  };

  reg.listen(
    window,
    'pointermove',
    (e) => {
      if (reduced || window.innerWidth <= 860) {
        hideCursor();
        return;
      }
      if ('pointerType' in e && e.pointerType === 'touch') {
        hideCursor();
        return;
      }
      targetX = e.clientX;
      targetY = e.clientY;
      if (!initialized) {
        initialized = true;
        x = targetX;
        y = targetY;
        cur.style.transform = `translate3d(${x.toFixed(1)}px, ${y.toFixed(1)}px, 0)`;
      } else if (!rafId && typeof requestAnimationFrame !== 'undefined') {
        lastTime = performance.now();
        rafId = requestAnimationFrame(tick);
      }

      cur.classList.add('is-on');
      const target = e.target;
      const interactive =
        target instanceof Element
          ? target.closest('a, button, summary, .probe-pill, .g-body, .g-step')
          : null;
      cur.classList.toggle('is-link', Boolean(interactive));
    },
    { passive: true },
  );

  reg.listen(window, 'resize', () => {
    if (window.innerWidth <= 860) hideCursor();
  });
  reg.listen(document, 'pointerleave', hideCursor);
  reg.listen(document.documentElement, 'mouseleave', hideCursor);
  reg.listen(window, 'blur', hideCursor);

  reg.onCleanup(() => {
    disposed = true;
    stopLoop();
    cur.classList.remove('is-on', 'is-link', 'is-drag');
    cur.style.transform = '';
  });
}

export function initMagnetic(reg?: LifecycleRegistry): void {
  if (!hasFinePointer() || prefersReducedMotion()) return;
  const buttons = $$<HTMLElement>('.btn, .nav__cta, .app-chip');

  buttons.forEach((btn) => {
    let curDx = 0;
    let curDy = 0;

    const reset = () => {
      if (curDx === 0 && curDy === 0 && !btn.style.transform) return;
      curDx = 0;
      curDy = 0;
      btn.style.transform = '';
    };

    listenWithReg(
      reg,
      btn,
      'pointermove',
      (ev) => {
        if (prefersReducedMotion()) {
          reset();
          return;
        }
        const e = readPointerEvent(ev);
        if (!e || e.isTouch) return;
        const r = btn.getBoundingClientRect();
        if (r.width <= 0 || r.height <= 0) return;

        // Subtract applied offset so center stays anchored to resting geometry (prevents edge flicker).
        const cx = r.left - curDx + r.width / 2;
        const cy = r.top - curDy + r.height / 2;
        const nx = clamp((e.clientX - cx) / Math.max(r.width / 2, 1), -1, 1);
        const ny = clamp((e.clientY - cy) / Math.max(r.height / 2, 1), -1, 1);
        const edge = Math.max(Math.abs(nx), Math.abs(ny));
        const taper = clamp((1 - edge) / 0.22, 0, 1);
        if (taper <= 0) {
          reset();
          return;
        }

        const maxX = Math.min(6, r.width * 0.08);
        const maxY = Math.min(5, r.height * 0.12);
        curDx = clamp(nx * maxX * taper, -maxX, maxX);
        curDy = clamp(ny * maxY * taper, -maxY, maxY);
        btn.style.transform = `translate3d(${curDx.toFixed(1)}px, ${curDy.toFixed(1)}px, 0)`;
      },
      { passive: true },
    );
    listenWithReg(reg, btn, 'pointerleave', reset);
    listenWithReg(reg, btn, 'pointercancel', reset);
  });

  reg?.onCleanup(() => {
    buttons.forEach((btn) => {
      btn.style.transform = '';
    });
  });
}

export function initFooterWord(reg: LifecycleRegistry): void {
  const host = $<HTMLElement>('#footBig');
  if (!host) return;
  const text = host.textContent?.trim() ?? '';
  host.textContent = '';
  host.setAttribute('aria-label', text);

  const spans: HTMLSpanElement[] = [];
  for (const ch of text) {
    const s = document.createElement('span');
    s.className = 'fl';
    s.textContent = ch === ' ' ? '\u00a0' : ch;
    s.setAttribute('aria-hidden', 'true');
    host.appendChild(s);
    spans.push(s);
  }
  if (!hasFinePointer()) return;

  let centers: Array<[number, number]> = [];
  let lastAlphas: string[] = spans.map(() => '');
  let disposed = false;

  const clearStyles = () => {
    spans.forEach((s, i) => {
      s.style.color = '';
      s.style.transition = '';
      lastAlphas[i] = '';
    });
  };

  let reduced = watchReducedMotion(reg, (next) => {
    reduced = next;
    if (reduced) clearStyles();
  });
  if (reduced) return;

  const measureCenters = () => {
    if (disposed) return;
    centers = spans.map((s) => {
      const r = s.getBoundingClientRect();
      return [r.left + r.width / 2 + window.scrollX, r.top + r.height / 2 + window.scrollY];
    });
  };

  measureCenters();
  bindResizeAndLoad(reg, host, measureCenters);
  if (document.fonts && document.fonts.ready) {
    document.fonts.ready.then(measureCenters);
  }

  let pointerX = 0;
  let pointerY = 0;
  let pointerSeen = false;
  reg.listen(
    window,
    'pointermove',
    (e) => {
      if ('pointerType' in e && e.pointerType === 'touch') return;
      pointerX = e.clientX;
      pointerY = e.clientY;
      pointerSeen = true;
    },
    { passive: true },
  );

  reg.whileVisible(host, () => {
    if (reduced || !pointerSeen || !centers.length) return;
    const mx = pointerX + window.scrollX;
    const my = pointerY + window.scrollY;
    for (let i = 0; i < spans.length; i++) {
      const s = spans[i];
      if (s.style.transition !== 'none') s.style.transition = 'none';
      const d = Math.hypot(mx - centers[i][0], my - centers[i][1]);
      const a = Math.max(0.14, 1 - d / 260).toFixed(2);
      if (lastAlphas[i] !== a) {
        lastAlphas[i] = a;
        s.style.color = `rgba(255, 255, 255, ${a})`;
      }
    }
  });

  reg.onCleanup(() => {
    disposed = true;
    clearStyles();
  });
}
