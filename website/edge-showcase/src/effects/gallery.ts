import {
  $,
  $$,
  clamp,
  escapeHtml,
  hasFinePointer,
  lerp,
  LifecycleRegistry,
  mouse,
  prefersReducedMotion,
  svgUse,
} from '../core/runtime';
import { Lang, VideoReel } from '../data/content';

export function initIndexHover(reg: LifecycleRegistry): void {
  if (!hasFinePointer()) return;
  const fl = $<HTMLElement>('#indexFloat');
  const sec = $<HTMLElement>('#apps');
  if (!fl || !sec) return;

  const imgs = $$<HTMLImageElement>('img[data-k]', fl);
  let x = mouse.x;
  let y = mouse.y;
  let active = false;

  $$<HTMLAnchorElement>('.index__list a').forEach((a) => {
    a.addEventListener('pointerenter', () => {
      active = true;
      fl.classList.add('is-on');
      const k = a.dataset.logo;
      imgs.forEach((im) => im.classList.toggle('is-on', im.dataset.k === k));
    });
    a.addEventListener('pointerleave', () => {
      active = false;
      fl.classList.remove('is-on');
    });
  });

  reg.whileVisible(sec, () => {
    if (!active) return;
    x = lerp(x, mouse.x + 88, 0.16);
    y = lerp(y, mouse.y - 10, 0.16);
    fl.style.transform = `translate3d(${x.toFixed(1)}px, ${y.toFixed(1)}px, 0) scale(1) rotate(2deg)`;
  });
}

export function initGalleryPhysics(reg: LifecycleRegistry): void {
  const root = $<HTMLElement>('#gPlay');
  const box = $<HTMLElement>('#gBodies');
  if (!root || !box) return;

  box.textContent = '';
  const kinds = ['g-yellow', 'g-red', 'g-green', 'g-blue'];
  let W = root.clientWidth || window.innerWidth;
  let H = root.clientHeight || window.innerHeight;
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
    ox: number;
    oy: number;
  }

  const bodies: Body[] = [];
  for (let i = 0; i < count; i++) {
    const s = base * (0.72 + Math.random() * 0.56);
    const el = document.createElement('div');
    el.className = 'g-body';
    el.style.width = `${s}px`;
    el.style.height = `${s}px`;
    el.appendChild(svgUse(kinds[i % 4]));
    box.appendChild(el);
    bodies.push({
      el,
      s,
      r: s * 0.46,
      pad: Math.max(6, s * 0.12),
      x: s + Math.random() * Math.max(40, W - 2 * s),
      y: -120 - Math.random() * 480 - i * 44,
      vx: (Math.random() - 0.5) * 120,
      vy: 0,
      a: Math.random() * 6.28,
      w: (Math.random() - 0.5) * 2,
      drag: false,
      touch: false,
      ox: 0,
      oy: 0,
    });
  }

  const G = 2400;
  const E = 0.25;
  const AIR_LIN = 0.9;
  const AIR_ANG = 1.6;
  const CONTACT_ANG = 7;
  const FLOOR_LIN = 7;
  const REST_VN = 0;
  const FRICTION = 0.25;
  const SPIN_TRANSFER = 0.03;
  const MAX_W = 14;
  const SLEEP_V = 6;
  const SLEEP_W = 0.06;
  const FLOOR_PAD = W < 700 ? 24 : 38;
  const FINE = hasFinePointer();

  let started = false;
  let drag: Body | null = null;
  let last = { x: 0, y: 0, t: 0 };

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

  reg.listen(window, 'resize', () => {
    W = root.clientWidth || window.innerWidth;
    H = root.clientHeight || window.innerHeight;
  });

  box.addEventListener('pointerdown', (e) => {
    const el = (e.target as Element | null)?.closest('.g-body');
    if (!el) return;
    const b = bodies.find((q) => q.el === el);
    if (!b) return;
    started = true;
    drag = b;
    b.drag = true;
    const r = root.getBoundingClientRect();
    b.ox = e.clientX - r.left - b.x;
    b.oy = e.clientY - r.top - b.y;
    last = { x: e.clientX, y: e.clientY, t: performance.now() };
    (el as HTMLElement).setPointerCapture?.(e.pointerId);
    document.querySelector('.cursor')?.classList.add('is-drag');
  });

  reg.listen(window, 'pointermove', (e) => {
    if (!drag) return;
    const r = root.getBoundingClientRect();
    const now = performance.now();
    const dt = Math.max(1, now - last.t) / 1000;
    drag.vx = lerp(drag.vx, (e.clientX - last.x) / dt, 0.5);
    drag.vy = lerp(drag.vy, (e.clientY - last.y) / dt, 0.5);
    drag.x = e.clientX - r.left - drag.ox;
    drag.y = e.clientY - r.top - drag.oy;
    last = { x: e.clientX, y: e.clientY, t: now };
  });

  const release = () => {
    if (!drag) return;
    drag.vx = clamp(drag.vx, -2600, 2600);
    drag.vy = clamp(drag.vy, -2600, 2600);
    drag.drag = false;
    drag = null;
    document.querySelector('.cursor')?.classList.remove('is-drag');
  };
  reg.listen(window, 'pointerup', release);
  reg.listen(window, 'pointercancel', release);

  const step = (dt: number) => {
    const r = root.getBoundingClientRect();
    const mx = mouse.x - r.left;
    const my = mouse.y - r.top;

    for (const b of bodies) {
      if (b.drag) {
        const k = Math.exp(-14 * dt);
        b.vx *= k;
        b.vy *= k;
        b.w = lerp(b.w, clamp(b.vx / 600, -MAX_W, MAX_W), 0.2);
        b.a += b.w * dt;
        continue;
      }
      b.vy += G * dt;
      if (FINE && !drag) {
        const dx = b.x - mx;
        const dy = b.y - my;
        const d = Math.hypot(dx, dy);
        if (d < b.r + 40 && d > 1) {
          const f = (1 - d / (b.r + 40)) * 2400 * dt;
          b.vx += (dx / d) * f;
          b.vy += (dy / d) * f;
        }
      }
      b.x += b.vx * dt;
      b.y += b.vy * dt;
      b.a += b.w * dt;
      const la = Math.exp(-AIR_LIN * dt);
      b.vx *= la;
      b.vy *= la;
      b.w *= Math.exp(-(b.touch ? CONTACT_ANG : AIR_ANG) * dt);
      b.touch = false;

      const floor = H - FLOOR_PAD - b.r;
      if (b.y > floor) {
        b.y = floor;
        b.touch = true;
        if (b.vy > 0) b.vy = b.vy > REST_VN ? -b.vy * E : 0;
        b.vx *= Math.exp(-FLOOR_LIN * dt);
        b.w = lerp(b.w, b.vx / b.r, 0.3);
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
          const dx = b.x - a.x;
          const dy = b.y - a.y;
          const md = a.r + a.pad + b.r + b.pad;
          const d2 = dx * dx + dy * dy;
          if (d2 >= md * md || d2 === 0) continue;
          const d = Math.sqrt(d2);
          const nx = dx / d;
          const ny = dy / d;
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
      if (b.drag) continue;
      b.w = clamp(b.w, -MAX_W, MAX_W);
      if (b.touch && Math.abs(b.w) < SLEEP_W) b.w = 0;
      if (b.touch && Math.abs(b.vx) < SLEEP_V) b.vx = 0;
    }
  };

  for (const b of bodies) {
    b.el.style.transform = `translate3d(${b.x - b.s / 2}px, ${b.y - b.s / 2}px, 0)`;
  }

  reg.whileVisible(root, (_, dt) => {
    if (!started || prefersReducedMotion()) return;
    const sub = 3;
    for (let i = 0; i < sub; i++) step(dt / sub);
    for (const b of bodies) {
      b.el.style.transform = `translate3d(${b.x - b.s / 2}px, ${b.y - b.s / 2}px, 0) rotate(${b.a}rad)`;
    }
  });
}

export function initGalleryVideo(reels: VideoReel[], lang: Lang, reg: LifecycleRegistry): void {
  const card = $<HTMLElement>('#gVideo');
  const video = $<HTMLVideoElement>('#gVideo video');
  const source = $<HTMLSourceElement>('#gVideo video source');
  const playBtn = $<HTMLButtonElement>('#gVideoBtn');
  const speedBtn = $<HTMLButtonElement>('#gVideoSpeed');
  const reelBtns = $$<HTMLButtonElement>('.g-reel-btn');
  const badgeEl = $<HTMLElement>('#gVideoBadge');
  const titleEl = $<HTMLElement>('#gVideoTitle');
  const descEl = $<HTMLElement>('#gVideoDesc');
  const chaptersHost = $<HTMLElement>('#gVideoChapters');
  if (!card || !video || !playBtn || !reels.length) return;

  let manualPause = false;
  let activeReelIdx = 0;
  let speeds = [1, 1.5, 2];
  let speedIdx = 0;
  const RM = prefersReducedMotion();

  const renderChapters = (reel: VideoReel) => {
    if (!chaptersHost) return;
    chaptersHost.innerHTML = reel.chapters
      .map(
        (ch, i) =>
          `<button class="g-chapter-btn ${i === 0 ? 'is-active' : ''}" type="button" data-time="${ch.time}">${escapeHtml(ch.label[lang])}</button>`,
      )
      .join('');
    $$<HTMLButtonElement>('.g-chapter-btn', chaptersHost).forEach((btn) => {
      btn.addEventListener('click', () => {
        const targetTime = Number(btn.dataset.time ?? '0');
        if (Number.isFinite(targetTime)) {
          video.currentTime = targetTime;
          manualPause = false;
          video.play?.()?.catch?.(() => undefined);
          $$<HTMLButtonElement>('.g-chapter-btn', chaptersHost).forEach((b) =>
            b.classList.toggle('is-active', b === btn),
          );
        }
      });
    });
  };

  const selectReel = (idx: number, autoPlay: boolean) => {
    const reel = reels[idx] ?? reels[0];
    activeReelIdx = idx;
    reelBtns.forEach((b, i) => b.classList.toggle('is-active', i === idx));
    if (badgeEl) badgeEl.textContent = reel.badge[lang];
    if (titleEl) titleEl.textContent = reel.title[lang];
    if (descEl) descEl.textContent = reel.desc[lang];
    video.poster = reel.poster;
    if (source) {
      source.src = reel.src;
      video.load?.();
    } else {
      video.src = reel.src;
    }
    video.playbackRate = speeds[speedIdx];
    renderChapters(reel);
    if (autoPlay && !RM) {
      manualPause = false;
      video.play?.()?.catch?.(() => undefined);
    }
  };

  if (typeof IntersectionObserver !== 'undefined') {
    const io = new IntersectionObserver(
      ([entry]) => {
        if (entry?.isIntersecting) {
          if (!manualPause && !RM) {
            video.play?.()?.catch?.(() => undefined);
          }
        } else {
          video.pause?.();
        }
      },
      { rootMargin: '160px 0px' },
    );
    reg.observe(io, card);
  }

  const syncPlayBtn = () => {
    playBtn.classList.toggle('is-paused', video.paused);
  };
  video.addEventListener('play', syncPlayBtn);
  video.addEventListener('pause', syncPlayBtn);
  syncPlayBtn();

  playBtn.addEventListener('click', () => {
    if (video.paused) {
      manualPause = false;
      video.play?.()?.catch?.(() => undefined);
    } else {
      manualPause = true;
      video.pause?.();
    }
  });

  speedBtn?.addEventListener('click', () => {
    speedIdx = (speedIdx + 1) % speeds.length;
    const rate = speeds[speedIdx];
    video.playbackRate = rate;
    speedBtn.textContent = `${rate}×`;
  });

  reelBtns.forEach((btn, i) => {
    btn.addEventListener('click', () => selectReel(i, true));
  });

  video.addEventListener('timeupdate', () => {
    const reel = reels[activeReelIdx];
    if (!reel || !chaptersHost) return;
    const t = video.currentTime;
    let activeCh = 0;
    for (let i = 0; i < reel.chapters.length; i++) {
      if (t >= reel.chapters[i].time) activeCh = i;
    }
    $$<HTMLButtonElement>('.g-chapter-btn', chaptersHost).forEach((b, i) =>
      b.classList.toggle('is-active', i === activeCh),
    );
  });

  renderChapters(reels[0]);
}

export function initGalleryFeatures(reg: LifecycleRegistry): void {
  const tile = $<HTMLElement>('#gTile');
  const steps = $$<HTMLElement>('.g-step');
  if (!tile || !steps.length) return;

  const activate = (target: HTMLElement) => {
    steps.forEach((s) => s.classList.toggle('is-active', s === target));
    tile.dataset.active = target.dataset.step ?? '0';
  };

  if (typeof IntersectionObserver !== 'undefined') {
    const io = new IntersectionObserver(
      (entries) => {
        entries.forEach((entry) => {
          if (entry.isIntersecting) activate(entry.target as HTMLElement);
        });
      },
      { rootMargin: '-42% 0px -42% 0px' },
    );
    steps.forEach((s) => reg.observe(io, s));
  }

  steps.forEach((s) => {
    s.addEventListener('click', () => activate(s));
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
  let hover = false;
  let dragging = false;
  let lx = 0;
  let dv = 0;
  const RM = prefersReducedMotion();

  wrap.addEventListener('mouseenter', () => {
    hover = true;
  });
  wrap.addEventListener('mouseleave', () => {
    hover = false;
  });
  wrap.addEventListener('pointerdown', (e) => {
    dragging = true;
    lx = e.clientX;
    wrap.setPointerCapture?.(e.pointerId);
  });
  wrap.addEventListener('pointermove', (e) => {
    if (!dragging) return;
    const d = e.clientX - lx;
    lx = e.clientX;
    x += d;
    dv = d;
  });
  const release = () => {
    dragging = false;
  };
  wrap.addEventListener('pointerup', release);
  wrap.addEventListener('pointercancel', release);

  reg.whileVisible(wrap, (_, dt) => {
    if (RM && !dragging) return;
    const sv = (window.scrollY - lastY) / Math.max(dt, 0.001);
    lastY = window.scrollY;
    sp = lerp(sp, hover ? 8 : speed + Math.abs(sv) * 0.22, 0.06);
    if (!dragging) {
      x -= sp * dt;
      x += dv;
      dv *= 0.92;
    }
    skew = lerp(skew, clamp(sv * 0.0032, -6, 6), 0.1);
    const half = track.scrollWidth / 2;
    if (half > 0) {
      while (x <= -half) x += half;
      while (x > 0) x -= half;
    }
    track.style.transform = `translate3d(${x.toFixed(1)}px, 0, 0) skewX(${(-skew).toFixed(2)}deg)`;
  });
}
