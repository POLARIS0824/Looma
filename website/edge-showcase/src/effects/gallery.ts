import {
  $,
  $$,
  clamp,
  hasFinePointer,
  lerp,
  LifecycleRegistry,
  mouse,
  prefersReducedMotion,
  svgUse,
} from '../core/runtime';
import { VideoChapter } from '../data/content';
import { bindResizeAndLoad, lerpRate, readPointerEvent, watchReducedMotion } from './motion';

export function initIndexHover(reg: LifecycleRegistry): void {
  if (!hasFinePointer()) return;
  const fl = $<HTMLElement>('#indexFloat');
  const sec = $<HTMLElement>('#apps');
  if (!fl || !sec) return;

  const imgs = $$<HTMLImageElement>('img[data-k]', fl);
  const links = $$<HTMLAnchorElement>('.index__list a');
  let x = 0;
  let y = 0;
  let targetX = 0;
  let targetY = 0;
  let active = false;
  let viaFocus = false;

  const clampTarget = (tx: number, ty: number): [number, number] => [
    clamp(tx, 84, Math.max(84, window.innerWidth - 84)),
    clamp(ty, 160, Math.max(160, window.innerHeight - 160)),
  ];

  const writeFloat = () => {
    fl.style.transform = `translate3d(${x.toFixed(1)}px, ${y.toFixed(1)}px, 0)`;
  };

  const showPreview = (a: HTMLAnchorElement, tx: number, ty: number, focused: boolean) => {
    const [cx, cy] = clampTarget(tx, ty);
    x = cx;
    y = cy;
    targetX = cx;
    targetY = cy;
    active = true;
    viaFocus = focused;
    const k = a.dataset.logo;
    imgs.forEach((im) => im.classList.toggle('is-on', im.dataset.k === k));
    writeFloat();
    fl.classList.add('is-on');
  };

  const hidePreview = () => {
    active = false;
    viaFocus = false;
    fl.classList.remove('is-on');
  };

  links.forEach((a) => {
    reg.listen(a, 'pointerenter', (ev) => {
      const pe = readPointerEvent(ev);
      if (!pe || pe.isTouch) return;
      const px = pe.clientX || mouse.x;
      const py = pe.clientY || mouse.y;
      showPreview(a, px + 88, py - 10, false);
    });
    reg.listen(a, 'pointermove', (ev) => {
      const pe = readPointerEvent(ev);
      if (!pe || pe.isTouch) return;
      viaFocus = false;
      const [cx, cy] = clampTarget(pe.clientX + 88, pe.clientY - 10);
      targetX = cx;
      targetY = cy;
    });
    reg.listen(a, 'pointerleave', hidePreview);
    reg.listen(a, 'focusin', () => {
      const r = a.getBoundingClientRect();
      showPreview(a, r.right - 140, r.top + r.height / 2, true);
    });
    reg.listen(a, 'focusout', hidePreview);
  });

  reg.whileVisible(sec, (_, dt) => {
    if (!active) return;
    if (!viaFocus && mouse.seen) {
      const [cx, cy] = clampTarget(mouse.x + 88, mouse.y - 10);
      targetX = cx;
      targetY = cy;
    }
    if (prefersReducedMotion()) {
      x = targetX;
      y = targetY;
      writeFloat();
      return;
    }
    x = lerpRate(x, targetX, 10.5, dt);
    y = lerpRate(y, targetY, 10.5, dt);
    writeFloat();
  });

  reg.onCleanup(() => {
    hidePreview();
    fl.style.transform = '';
  });
}

export function initGalleryPhysics(reg: LifecycleRegistry): void {
  const root = $<HTMLElement>('#gPlay');
  const box = $<HTMLElement>('#gBodies');
  if (!root || !box) return;

  box.textContent = '';
  const kinds = ['g-yellow', 'g-red', 'g-green', 'g-blue'];
  let W = root.clientWidth || window.innerWidth || 1200;
  let H = root.clientHeight || window.innerHeight || 760;
  let FLOOR_PAD = W < 700 ? 24 : 38;
  const count = W < 700 ? 11 : Math.round(clamp(W / 84, 15, 24));
  const base = (W < 700 ? 64 : clamp(W * 0.072, 90, 136)) * 1.05;

  interface Body {
    el: HTMLDivElement;
    s: number;
    r: number;
    pad: number;
    x: number;
    y: number;
    vx: number;
    vy: number;
    a: number;
    w: number;
    drag: boolean;
    touch: boolean;
    asleep: boolean;
    stillTime: number;
    rx: number;
    ry: number;
    ra: number;
    ox: number;
    oy: number;
  }

  let RM = prefersReducedMotion();
  const bodies: Body[] = [];
  for (let i = 0; i < count; i++) {
    const s = base * (0.72 + Math.random() * 0.56);
    const r = s * 0.46;
    const el = document.createElement('div');
    el.className = 'g-body';
    el.style.width = `${s}px`;
    el.style.height = `${s}px`;
    el.appendChild(svgUse(kinds[i % 4]));
    box.appendChild(el);
    // Bias initial desktop spawns toward the right/lower area so falling shapes don't cover top-left heading.
    const xMin = W >= 700 ? Math.min(W * 0.44, Math.max(r, W - 2 * s)) : r;
    const xMax = Math.max(xMin + 20, W - r);
    const spawnX = xMin + Math.random() * (xMax - xMin);
    const spawnY =
      W >= 700
        ? Math.min(H * 0.14, 120) - Math.random() * 200 - i * 24
        : -80 - Math.random() * 320 - i * 32;
    bodies.push({
      el,
      s,
      r,
      pad: Math.max(6, s * 0.12),
      x: spawnX,
      y: spawnY,
      vx: (Math.random() - 0.5) * 90,
      vy: 0,
      a: Math.random() * 6.28,
      w: (Math.random() - 0.5) * 2,
      drag: false,
      touch: false,
      asleep: false,
      stillTime: 0,
      rx: Number.NaN,
      ry: Number.NaN,
      ra: Number.NaN,
      ox: 0,
      oy: 0,
    });
  }

  const writeTransform = (b: Body, force = false) => {
    if (
      !force &&
      Math.abs(b.x - b.rx) <= 0.05 &&
      Math.abs(b.y - b.ry) <= 0.05 &&
      Math.abs(b.a - b.ra) <= 0.001
    ) {
      return;
    }
    b.rx = b.x;
    b.ry = b.y;
    b.ra = b.a;
    b.el.style.transform = `translate3d(${(b.x - b.s / 2).toFixed(2)}px, ${(b.y - b.s / 2).toFixed(2)}px, 0) rotate(${b.a.toFixed(4)}rad)`;
  };

  const arrangeReducedMotionLayout = () => {
    const startX = W >= 700 ? W * 0.34 : bodies[0]?.r ?? 40;
    const endX = Math.max(startX + 40, W - 36);
    const span = Math.max(40, endX - startX);
    const cols = Math.max(4, Math.ceil(bodies.length / 2));

    bodies.forEach((b, idx) => {
      const row = Math.floor(idx / cols);
      const col = idx % cols;
      const frac = cols > 1 ? col / (cols - 1) : 0.5;
      b.x = clamp(startX + frac * span + (row % 2 ? 22 : -12), b.r, Math.max(b.r, W - b.r));
      b.y = clamp(
        H - FLOOR_PAD - b.r - row * (b.r * 1.85),
        b.r,
        Math.max(b.r, H - FLOOR_PAD - b.r),
      );
      b.vx = 0;
      b.vy = 0;
      b.w = 0;
      b.a = ((idx * 1.13) % 1.4) - 0.7;
      b.asleep = true;
    });

    // Separate overlapping neighbors cleanly while resting on floor/walls
    for (let it = 0; it < 6; it++) {
      for (let i = 0; i < bodies.length; i++) {
        for (let j = i + 1; j < bodies.length; j++) {
          const a = bodies[i];
          const b = bodies[j];
          const dx = b.x - a.x;
          const dy = b.y - a.y;
          const md = a.r + a.pad + b.r + b.pad;
          const d2 = dx * dx + dy * dy;
          if (d2 >= md * md) continue;
          const d = d2 > 1e-6 ? Math.sqrt(d2) : 0.01;
          const nx = d2 > 1e-6 ? dx / d : 0.8;
          const ny = d2 > 1e-6 ? dy / d : -0.6;
          const ov = (md - d) * 0.5;
          a.x -= nx * ov;
          a.y -= ny * ov;
          b.x += nx * ov;
          b.y += ny * ov;
        }
      }
      for (const b of bodies) {
        b.x = clamp(b.x, b.r, Math.max(b.r, W - b.r));
        b.y = clamp(b.y, b.r, Math.max(b.r, H - FLOOR_PAD - b.r));
      }
    }

    bodies.forEach((b) => writeTransform(b, true));
  };

  const G = 2400;
  const E = 0.25;
  const AIR_LIN = 0.9;
  const AIR_ANG = 1.6;
  const CONTACT_ANG = 7;
  const FLOOR_LIN = 7;
  const REST_VN = 28;
  const FRICTION = 0.25;
  const SPIN_TRANSFER = 0.03;
  const MAX_W = 14;
  const SLEEP_V = 6;
  const SLEEP_W = 0.06;
  const FINE = hasFinePointer();

  let started = false;
  let drag: Body | null = null;
  let activePointerId: number | null = null;
  let last = { x: 0, y: 0, t: 0 };

  const wakeAll = () => {
    for (const b of bodies) {
      b.asleep = false;
      b.stillTime = 0;
    }
  };

  if (typeof IntersectionObserver !== 'undefined') {
    const io = new IntersectionObserver(
      ([entry]) => {
        if (entry?.isIntersecting) started = true;
      },
      { threshold: 0.22 },
    );
    reg.observe(io, root);
  } else {
    started = true;
  }

  const resize = () => {
    W = root.clientWidth || window.innerWidth || 1200;
    H = root.clientHeight || window.innerHeight || 760;
    FLOOR_PAD = W < 700 ? 24 : 38;
    if (RM) {
      arrangeReducedMotionLayout();
      return;
    }
    for (const b of bodies) {
      b.x = clamp(b.x, b.r, Math.max(b.r, W - b.r));
      if (b.y > H - FLOOR_PAD - b.r) {
        b.y = Math.max(b.r, H - FLOOR_PAD - b.r);
      }
      b.asleep = false;
      b.stillTime = 0;
    }
  };

  RM = watchReducedMotion(reg, (next) => {
    RM = next;
    if (RM) {
      arrangeReducedMotionLayout();
    } else {
      wakeAll();
    }
  });

  bindResizeAndLoad(reg, root, resize);

  reg.listen(box, 'pointerdown', (ev) => {
    const e = readPointerEvent(ev);
    if (!e || activePointerId !== null) return;
    const el = ev.target instanceof Element ? ev.target.closest('.g-body') : null;
    if (!el) return;
    const b = bodies.find((q) => q.el === el);
    if (!b) return;
    started = true;
    wakeAll();
    activePointerId = e.pointerId;
    drag = b;
    b.drag = true;
    b.asleep = false;
    const r = root.getBoundingClientRect();
    b.ox = e.clientX - r.left - b.x;
    b.oy = e.clientY - r.top - b.y;
    last = { x: e.clientX, y: e.clientY, t: performance.now() };
    if (el instanceof HTMLElement) el.setPointerCapture?.(e.pointerId);
    document.querySelector('.cursor')?.classList.add('is-drag');
  });

  reg.listen(window, 'pointermove', (ev) => {
    const e = readPointerEvent(ev);
    if (!e || !drag || e.pointerId !== activePointerId) return;
    const r = root.getBoundingClientRect();
    const now = performance.now();
    const dt = Math.max(1, now - last.t) / 1000;
    drag.vx = lerp(drag.vx, (e.clientX - last.x) / dt, 0.5);
    drag.vy = lerp(drag.vy, (e.clientY - last.y) / dt, 0.5);
    drag.x = clamp(e.clientX - r.left - drag.ox, drag.r, Math.max(drag.r, W - drag.r));
    drag.y = clamp(e.clientY - r.top - drag.oy, drag.r, Math.max(drag.r, H - FLOOR_PAD - drag.r));
    last = { x: e.clientX, y: e.clientY, t: now };
    if (RM) {
      writeTransform(drag, true);
    }
  });

  const release = (ev: Event) => {
    if (!drag) return;
    const e = readPointerEvent(ev);
    if (e && activePointerId !== null && e.pointerId !== activePointerId) {
      return;
    }
    drag.vx = clamp(drag.vx, -2600, 2600);
    drag.vy = clamp(drag.vy, -2600, 2600);
    drag.drag = false;
    drag.stillTime = 0;
    drag = null;
    activePointerId = null;
    document.querySelector('.cursor')?.classList.remove('is-drag');
  };
  reg.listen(window, 'pointerup', release);
  reg.listen(window, 'pointercancel', release);

  const step = (dt: number) => {
    const r = root.getBoundingClientRect();
    const mx = mouse.x - r.left;
    const my = mouse.y - r.top;
    const canRepel = FINE && mouse.seen && !drag;

    for (const b of bodies) {
      if (b.drag) {
        const k = Math.exp(-14 * dt);
        b.vx *= k;
        b.vy *= k;
        b.w = lerpRate(b.w, clamp(b.vx / 600, -MAX_W, MAX_W), 13.5, dt);
        b.a += b.w * dt;
        continue;
      }

      if (canRepel) {
        const dx = b.x - mx;
        const dy = b.y - my;
        const d = Math.hypot(dx, dy);
        if (d < b.r + 40 && d > 1) {
          b.asleep = false;
          b.stillTime = 0;
          const f = (1 - d / (b.r + 40)) * 2400 * dt;
          b.vx += (dx / d) * f;
          b.vy += (dy / d) * f;
        }
      }

      if (b.asleep) continue;

      b.vy += G * dt;
      b.x += b.vx * dt;
      b.y += b.vy * dt;
      b.a += b.w * dt;
      const la = Math.exp(-AIR_LIN * dt);
      b.vx *= la;
      b.vy *= la;
      b.w *= Math.exp(-(b.touch ? CONTACT_ANG : AIR_ANG) * dt);
      b.touch = false;

      const floor = Math.max(b.r, H - FLOOR_PAD - b.r);
      if (b.y > floor) {
        b.y = floor;
        b.touch = true;
        if (b.vy > 0) b.vy = b.vy > REST_VN ? -b.vy * E : 0;
        b.vx *= Math.exp(-FLOOR_LIN * dt);
        b.w = lerpRate(b.w, b.vx / b.r, 21, dt);
      } else if (b.y < b.r) {
        b.y = b.r;
        if (b.vy < 0) b.vy = Math.abs(b.vy) * E;
        b.w *= 0.8;
        b.touch = true;
      }

      if (b.x < b.r) {
        b.x = b.r;
        b.vx = Math.abs(b.vx) * E;
        b.w *= 0.7;
        b.touch = true;
      }
      if (b.x > W - b.r) {
        b.x = W - b.r;
        b.vx = -Math.abs(b.vx) * E;
        b.w *= 0.7;
        b.touch = true;
      }
    }

    for (let it = 0; it < 3; it++) {
      for (let i = 0; i < bodies.length; i++) {
        for (let j = i + 1; j < bodies.length; j++) {
          const a = bodies[i];
          const b = bodies[j];
          if (a.asleep && b.asleep) continue;
          const dx = b.x - a.x;
          const dy = b.y - a.y;
          const md = a.r + a.pad + b.r + b.pad;
          const d2 = dx * dx + dy * dy;
          if (d2 >= md * md) continue;

          let nx: number;
          let ny: number;
          let d: number;
          if (d2 < 1e-6) {
            const ang = ((i * 1.618 + j * 0.754) % 1) * Math.PI * 2;
            nx = Math.cos(ang);
            ny = Math.sin(ang);
            d = 0.01;
          } else {
            d = Math.sqrt(d2);
            nx = dx / d;
            ny = dy / d;
          }

          const ov = md - d;
          const wa = a.drag ? 0 : b.drag ? 1 : 0.5;
          const wb = b.drag ? 0 : a.drag ? 1 : 0.5;
          a.x -= nx * ov * wa;
          a.y -= ny * ov * wa;
          b.x += nx * ov * wb;
          b.y += ny * ov * wb;
          a.touch = b.touch = true;

          const rvx = b.vx - a.vx;
          const rvy = b.vy - a.vy;
          const vn = rvx * nx + rvy * ny;
          if (vn < 0) {
            if (-vn > REST_VN) {
              a.asleep = false;
              b.asleep = false;
              a.stillTime = 0;
              b.stillTime = 0;
            }
            const inv = (a.drag ? 0 : 1) + (b.drag ? 0 : 1) || 1;
            const e = -vn > REST_VN ? E : 0;
            const j2 = (-(1 + e) * vn) / inv;
            if (!a.drag) {
              a.vx -= j2 * nx;
              a.vy -= j2 * ny;
            }
            if (!b.drag) {
              b.vx += j2 * nx;
              b.vy += j2 * ny;
            }
            const tx = -ny;
            const ty = nx;
            const vt = rvx * tx + rvy * ty;
            const jt = clamp((vt * FRICTION) / inv, -Math.abs(j2), Math.abs(j2));
            if (!a.drag) {
              a.vx += jt * tx;
              a.vy += jt * ty;
            }
            if (!b.drag) {
              b.vx -= jt * tx;
              b.vy -= jt * ty;
            }
            if (-vn > REST_VN) {
              if (!a.drag) a.w += (vt / a.r) * SPIN_TRANSFER;
              if (!b.drag) b.w -= (vt / b.r) * SPIN_TRANSFER;
            }
          }
        }
      }
    }

    for (const b of bodies) {
      if (b.drag || b.asleep) continue;
      b.w = clamp(b.w, -MAX_W, MAX_W);
      if (b.touch && Math.abs(b.w) < SLEEP_W) b.w = 0;
      if (b.touch && Math.abs(b.vx) < SLEEP_V) b.vx = 0;
      if (b.touch && Math.abs(b.vy) < SLEEP_V) b.vy = 0;

      if (b.touch && b.vx === 0 && b.vy === 0 && b.w === 0) {
        b.stillTime += dt;
        if (b.stillTime >= 0.25) {
          b.asleep = true;
        }
      } else {
        b.stillTime = 0;
      }
    }
  };

  if (RM) {
    arrangeReducedMotionLayout();
  } else {
    for (const b of bodies) {
      writeTransform(b, true);
    }
  }

  reg.whileVisible(root, (_, dt) => {
    if (!started || RM) return;
    if (bodies.every((b) => b.asleep && !b.drag)) {
      if (FINE && mouse.seen) {
        const r = root.getBoundingClientRect();
        const mx = mouse.x - r.left;
        const my = mouse.y - r.top;
        const near = bodies.some((b) => Math.hypot(b.x - mx, b.y - my) < b.r + 44);
        if (!near) return;
      } else {
        return;
      }
    }
    const sub = 3;
    const subDt = clamp(dt, 0, 0.05) / sub;
    for (let i = 0; i < sub; i++) step(subDt);
    for (const b of bodies) {
      if (b.asleep && !b.drag) continue;
      writeTransform(b);
    }
  });

  reg.onCleanup(() => {
    drag = null;
    activePointerId = null;
    document.querySelector('.cursor')?.classList.remove('is-drag');
  });
}

export function initGalleryVideo(chapters: VideoChapter[], reg: LifecycleRegistry): void {
  const card = $<HTMLElement>('#gVideo');
  const video = $<HTMLVideoElement>('#gVideo video');
  const playBtn = $<HTMLButtonElement>('#gVideoBtn');
  const chBtns = $$<HTMLButtonElement>('.g-chapter-btn');
  if (!card || !video || !playBtn) return;

  const isZh = document.documentElement.lang.toLowerCase().startsWith('zh');
  let manualPause = false;
  let pendingSeek: number | null = null;
  const safePause = () => {
    if (!video.paused) {
      try {
        video.pause?.();
      } catch {
        // Ignore unimplemented media pause in headless DOM tests.
      }
    }
  };

  let RM = watchReducedMotion(reg, (next) => {
    RM = next;
    if (RM) safePause();
  });

  if (typeof IntersectionObserver !== 'undefined') {
    const io = new IntersectionObserver(
      ([entry]) => {
        const inactiveSlide = card.closest('.stage-slide:not(.is-active)');
        if (entry?.isIntersecting && !inactiveSlide) {
          if (!manualPause && !RM) {
            video.play?.().catch(() => undefined);
          }
        } else {
          safePause();
        }
      },
      { rootMargin: '160px 0px' },
    );
    reg.observe(io, card);
  }

  const syncPlayBtn = () => {
    const paused = video.paused;
    playBtn.classList.toggle('is-paused', paused);
    playBtn.setAttribute(
      'aria-label',
      paused ? (isZh ? '播放演示视频' : 'Play video') : isZh ? '暂停演示视频' : 'Pause video',
    );
  };
  reg.listen(video, 'play', syncPlayBtn);
  reg.listen(video, 'pause', syncPlayBtn);
  syncPlayBtn();

  reg.listen(video, 'loadedmetadata', () => {
    if (pendingSeek !== null) {
      video.currentTime = pendingSeek;
      pendingSeek = null;
    }
  });

  reg.listen(playBtn, 'click', () => {
    if (video.paused) {
      manualPause = false;
      video.play?.().catch(() => undefined);
    } else {
      manualPause = true;
      safePause();
    }
  });

  chBtns.forEach((btn) => {
    reg.listen(btn, 'click', () => {
      const targetTime = Number(btn.dataset.time ?? '0');
      if (Number.isFinite(targetTime)) {
        if (video.readyState >= 1) {
          video.currentTime = targetTime;
          pendingSeek = null;
        } else {
          pendingSeek = targetTime;
        }
        manualPause = false;
        video.play?.().catch(() => undefined);
        chBtns.forEach((b) => b.classList.toggle('is-active', b === btn));
      }
    });
  });

  reg.listen(video, 'timeupdate', () => {
    if (pendingSeek !== null) return;
    const t = video.currentTime;
    let activeIdx = 0;
    for (let i = 0; i < chapters.length; i++) {
      if (t >= chapters[i].time) activeIdx = i;
    }
    chBtns.forEach((b, i) => b.classList.toggle('is-active', i === activeIdx));
  });

  reg.onCleanup(() => {
    pendingSeek = null;
    safePause();
  });
}

export function initGalleryFeatures(reg: LifecycleRegistry): void {
  const tile = $<HTMLElement>('#gTile');
  const steps = $$<HTMLElement>('.g-step');
  if (!tile || !steps.length) return;

  const activate = (target: HTMLElement) => {
    steps.forEach((s) => s.classList.toggle('is-active', s === target));
    tile.dataset.active = target.dataset.step ?? '0';
  };

  let io: IntersectionObserver | null = null;
  let lastMobile: boolean | null = null;

  const setupObserver = () => {
    if (typeof IntersectionObserver === 'undefined') return;
    const isMobile = window.innerWidth <= 860;
    if (lastMobile === isMobile && io) return;
    lastMobile = isMobile;
    io?.disconnect();
    // On <=860px the sticky preview tile sits at top ~82..380px, so observe the lower band below it.
    const rootMargin = isMobile ? '-52% 0px -24% 0px' : '-42% 0px -42% 0px';
    io = new IntersectionObserver(
      (entries) => {
        entries.forEach((entry) => {
          if (entry.isIntersecting && entry.target instanceof HTMLElement) {
            activate(entry.target);
          }
        });
      },
      { rootMargin },
    );
    steps.forEach((s) => io?.observe(s));
  };

  setupObserver();
  reg.listen(window, 'resize', setupObserver);
  reg.onCleanup(() => {
    io?.disconnect();
    io = null;
  });

  steps.forEach((s) => {
    if (!s.hasAttribute('role')) s.setAttribute('role', 'button');
    if (!s.hasAttribute('tabindex')) s.setAttribute('tabindex', '0');
    reg.listen(s, 'click', () => activate(s));
    reg.listen(s, 'keydown', (e) => {
      if (e instanceof KeyboardEvent && (e.key === 'Enter' || e.key === ' ')) {
        e.preventDefault();
        activate(s);
      }
    });
  });
  activate(steps[0]);
}

export function initMarquee(reg: LifecycleRegistry): void {
  const wrap = $<HTMLElement>('#marquee');
  const track = $<HTMLElement>('#marqueeTrack');
  if (!wrap || !track) return;

  let x = 0;
  const speed = 44;
  let sp = speed;
  let skew = 0;
  let lastY = window.scrollY;
  let needScrollReset = true;
  let hover = false;
  let dragging = false;
  let activePointerId: number | null = null;
  let lx = 0;
  let lastDragTime = 0;
  let dv = 0;
  let cycleWidth = 0;

  let RM = watchReducedMotion(reg, (next) => {
    RM = next;
    if (RM && !dragging) {
      skew = 0;
      dv = 0;
      sp = 0;
      track.style.transform = `translate3d(${x.toFixed(1)}px, 0, 0) skewX(0deg)`;
    }
  });

  const measureCycle = () => {
    const cards = $$<HTMLElement>('.phone-card', track);
    const halfCount = Math.floor(cards.length / 2);
    if (halfCount > 0 && cards[halfCount] && cards[0]) {
      const diff = cards[halfCount].offsetLeft - cards[0].offsetLeft;
      cycleWidth = diff > 0 ? diff : track.scrollWidth / 2;
    } else {
      cycleWidth = track.scrollWidth / 2;
    }
  };

  measureCycle();
  bindResizeAndLoad(reg, wrap, measureCycle);

  const wrapX = () => {
    if (cycleWidth > 0) {
      while (x <= -cycleWidth) x += cycleWidth;
      while (x > 0) x -= cycleWidth;
    }
  };

  if (typeof IntersectionObserver !== 'undefined') {
    const io = new IntersectionObserver(
      ([entry]) => {
        if (entry?.isIntersecting) {
          lastY = window.scrollY;
          needScrollReset = true;
        } else {
          needScrollReset = true;
        }
      },
      { rootMargin: '120px' },
    );
    io.observe(wrap);
    reg.onCleanup(() => io.disconnect());
  }

  reg.listen(wrap, 'mouseenter', () => {
    hover = true;
  });
  reg.listen(wrap, 'mouseleave', () => {
    hover = false;
  });
  reg.listen(wrap, 'pointerdown', (ev) => {
    const e = readPointerEvent(ev);
    if (!e || activePointerId !== null) return;
    activePointerId = e.pointerId;
    dragging = true;
    lx = e.clientX;
    lastDragTime = performance.now();
    dv = 0;
    wrap.setPointerCapture?.(e.pointerId);
  });
  reg.listen(wrap, 'pointermove', (ev) => {
    const e = readPointerEvent(ev);
    if (!e || !dragging || (activePointerId !== null && e.pointerId !== activePointerId)) return;
    const now = performance.now();
    const d = e.clientX - lx;
    const dragDt = Math.max(4, now - lastDragTime) / 1000;
    lx = e.clientX;
    lastDragTime = now;
    x += d;
    dv = lerp(dv, clamp(d / dragDt, -2400, 2400), 0.5);
    if (RM) {
      wrapX();
      track.style.transform = `translate3d(${x.toFixed(1)}px, 0, 0) skewX(0deg)`;
    }
  });
  const release = (ev: Event) => {
    if (!dragging) return;
    const e = readPointerEvent(ev);
    if (e && activePointerId !== null && e.pointerId !== activePointerId) {
      return;
    }
    if (performance.now() - lastDragTime > 90) dv = 0;
    dragging = false;
    activePointerId = null;
  };
  reg.listen(wrap, 'pointerup', release);
  reg.listen(wrap, 'pointercancel', release);

  reg.whileVisible(wrap, (_, dt) => {
    if (RM && !dragging) {
      if (skew !== 0 || dv !== 0) {
        skew = 0;
        dv = 0;
        sp = 0;
        wrapX();
        track.style.transform = `translate3d(${x.toFixed(1)}px, 0, 0) skewX(0deg)`;
      }
      return;
    }

    const sv = needScrollReset ? 0 : (window.scrollY - lastY) / Math.max(dt, 0.008);
    needScrollReset = false;
    lastY = window.scrollY;

    sp = lerpRate(sp, hover ? 8 : speed + Math.min(Math.abs(sv) * 0.22, 420), 3.7, dt);
    if (!dragging) {
      x -= sp * dt;
      x += dv * dt;
      dv *= Math.exp(-4.5 * dt);
      if (Math.abs(dv) < 1) dv = 0;
    }
    skew = RM ? 0 : lerpRate(skew, clamp(sv * 0.0032, -6, 6), 6.3, dt);
    wrapX();
    track.style.transform = `translate3d(${x.toFixed(1)}px, 0, 0) skewX(${(-skew).toFixed(2)}deg)`;
  });

  reg.onCleanup(() => {
    dragging = false;
    activePointerId = null;
    track.style.transform = '';
  });
}
