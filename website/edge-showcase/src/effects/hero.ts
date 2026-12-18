import {
  $,
  $$,
  clamp,
  hasFinePointer,
  lerp,
  LifecycleRegistry,
  mouse,
  prefersReducedMotion,
  roundRectPath,
} from '../core/runtime';
import {
  bindResizeAndLoad,
  lerpRate,
  syncCanvasViewport,
  watchReducedMotion,
} from './motion';

export function initHeroCanvas(reg: LifecycleRegistry): void {
  const hero = $<HTMLElement>('#top');
  const cv = $<HTMLCanvasElement>('#heroCanvas');
  const devEl = $<HTMLElement>('#heroDevice');
  if (!hero || !cv || !devEl) return;

  const ctx = cv.getContext?.('2d');
  if (!ctx) return;

  const COLS = ['#258bfd', '#4285f4', '#8ab4f8', '#19b94e', '#81c995', '#fec911', '#fa4438'];
  let W = 0;
  let H = 0;
  let D = { x: 0, y: 0, w: 300, h: 600, r: 48, cx: 150, cy: 300 };
  let grid = new Float32Array(0);
  let parts: Array<{ x: number; y: number; px: number; py: number; vx: number; vy: number; c: number }> = [];
  let buckets: Array<typeof parts> = [];
  let small = false;
  const pings: Array<{ x: number; y: number; a: number; t: number }> = [];

  const A1 = 0.017;
  const B1 = 0.013;
  const C1 = 0.009;
  const C2 = 0.006;
  const FLOW = 2400;
  const STATIC_T = 2.4;

  const sdf = (px: number, py: number): number => {
    const hx = D.w / 2 - D.r;
    const hy = D.h / 2 - D.r;
    const qx = Math.abs(px - D.cx) - hx;
    const qy = Math.abs(py - D.cy) - hy;
    return Math.hypot(Math.max(qx, 0), Math.max(qy, 0)) + Math.min(Math.max(qx, qy), 0) - D.r;
  };

  const normal = (px: number, py: number): [number, number] => {
    const nx = sdf(px + 1, py) - sdf(px - 1, py);
    const ny = sdf(px, py + 1) - sdf(px, py - 1);
    const len = Math.hypot(nx, ny) || 1;
    return [nx / len, ny / len];
  };

  const flowAt = (px: number, py: number, t: number): [number, number] => {
    const X = px - D.x;
    const Y = py - D.y;
    const s1 = Math.sin(X * A1 + t * 0.5);
    const c1 = Math.cos(X * A1 + t * 0.5);
    const s2 = Math.sin(Y * B1 - t * 0.35);
    const c2 = Math.cos(Y * B1 - t * 0.35);
    const c3 = Math.cos((X + Y) * C1 + t * 0.25);
    const c4 = Math.cos((X - Y) * C2 - t * 0.3);
    const dPx = A1 * c1 * c2 + 0.6 * C1 * c3 + 0.4 * C2 * c4;
    const dPy = -B1 * s1 * s2 + 0.6 * C1 * c3 - 0.4 * C2 * c4;
    return [dPy * FLOW, -dPx * FLOW];
  };

  const FINE = hasFinePointer();
  let RM = prefersReducedMotion();

  const drawFrame = (t: number, dt: number) => {
    if (!W || !H) return;
    const stepDt = RM ? 0 : clamp(dt, 0, 0.05);
    const animT = RM ? STATIC_T : t;
    ctx.clearRect(0, 0, W, H);

    const hr = hero.getBoundingClientRect();
    const mx = mouse.x - hr.left;
    const my = mouse.y - hr.top;
    const hasPointer = FINE && mouse.seen && !RM;

    const ringR = (animT * 110) % 1000;
    const ringFade = 1 - ringR / 1000;

    // Ambient dot grid + expanding privacy sonar ring
    ctx.fillStyle = '#ffffff';
    for (let i = 0; i < grid.length; i += 3) {
      const s = grid[i + 2];
      if (s < 6) continue;
      const x = grid[i];
      const y = grid[i + 1];
      let a = 0.07;
      if (hasPointer) {
        const dm = (x - mx) * (x - mx) + (y - my) * (y - my);
        if (dm < 90000) a += 0.52 * Math.exp(-dm / 14000);
      }
      const dr = Math.abs(s - ringR);
      if (dr < 46) a += 0.25 * (1 - dr / 46) * ringFade;
      ctx.globalAlpha = a > 0.85 ? 0.85 : a;
      ctx.fillRect(x - 0.8, y - 0.8, 1.6, 1.6);
    }
    ctx.globalAlpha = 1;

    // Fade phone silhouette & particle flow smoothly below 1120px when behind headline
    const phoneOpacity =
      W > 1120
        ? 1
        : W > 860
          ? lerp(0.48, 0.95, (W - 860) / 260)
          : lerp(0.32, 0.48, clamp((W - 420) / 440, 0, 1));

    // Phone silhouette container
    ctx.save();
    ctx.globalAlpha = phoneOpacity;
    roundRectPath(ctx, D.x, D.y, D.w, D.h, D.r);
    const g = ctx.createLinearGradient(D.x, D.y, D.x + D.w, D.y + D.h);
    g.addColorStop(0, 'rgba(37, 139, 253, 0.12)');
    g.addColorStop(1, 'rgba(25, 185, 78, 0.06)');
    ctx.fillStyle = g;
    ctx.fill();
    ctx.lineWidth = 1.2;
    ctx.strokeStyle = 'rgba(255, 255, 255, 0.25)';
    ctx.stroke();

    // Top speaker/sensor pill
    roundRectPath(ctx, D.cx - D.w * 0.12, D.y + 16, D.w * 0.24, 10, 5);
    ctx.fillStyle = 'rgba(255, 255, 255, 0.14)';
    ctx.fill();
    ctx.restore();

    // Divergence-free flow trapped inside device SDF
    const inside = hasPointer && sdf(mx, my) < 0;
    const damp = Math.exp(-1.15 * stepDt);
    const jitterScale = stepDt > 0 ? 22 * Math.sqrt(stepDt) : 0;

    ctx.save();
    roundRectPath(ctx, D.x, D.y, D.w, D.h, D.r);
    ctx.clip();
    ctx.globalCompositeOperation = 'lighter';
    ctx.lineCap = 'round';
    ctx.lineWidth = small ? 1.4 : 1.8;
    ctx.globalAlpha = (small ? 0.5 : 0.9) * phoneOpacity;

    for (let ci = 0; ci < buckets.length; ci++) {
      ctx.strokeStyle = COLS[ci];
      ctx.beginPath();
      for (const p of buckets[ci]) {
        if (stepDt > 0) {
          const [fx, fy] = flowAt(p.x, p.y, animT);
          p.vx += (fx - p.vx) * 1.6 * stepDt + (Math.random() - 0.5) * jitterScale;
          p.vy += (fy - p.vy) * 1.6 * stepDt + (Math.random() - 0.5) * jitterScale;

          if (inside) {
            const dx = p.x - mx;
            const dy = p.y - my;
            const d2 = dx * dx + dy * dy;
            if (d2 < 19000) {
              const d = Math.sqrt(d2) + 0.01;
              const f = (1 - d2 / 19000) * 520 * stepDt;
              p.vx += (-dy / d) * f + (dx / d) * f * 0.35;
              p.vy += (dx / d) * f + (dy / d) * f * 0.35;
            }
          }

          p.vx *= damp;
          p.vy *= damp;
          p.px = lerpRate(p.px, p.x, 6, stepDt);
          p.py = lerpRate(p.py, p.y, 6, stepDt);
          p.x += p.vx * stepDt;
          p.y += p.vy * stepDt;

          const dist = sdf(p.x, p.y);
          if (dist > -3) {
            const [nx, ny] = normal(p.x, p.y);
            p.x -= nx * (dist + 3);
            p.y -= ny * (dist + 3);
            // Reset trail anchor inside device so boundary bounces never draw tails outside
            if (sdf(p.px, p.py) > -3) {
              p.px = p.x;
              p.py = p.y;
            }
            const vn = p.vx * nx + p.vy * ny;
            if (vn > 0) {
              p.vx -= 2 * vn * nx;
              p.vy -= 2 * vn * ny;
              if (vn > 22 && pings.length < 32 && Math.random() < 0.28) {
                pings.push({ x: p.x + nx * 3, y: p.y + ny * 3, a: Math.atan2(ny, nx), t: 0 });
              }
            }
          }
        }

        ctx.moveTo(p.px, p.py);
        ctx.lineTo(p.x + 0.01, p.y);
      }
      ctx.stroke();
    }
    ctx.restore();

    if (!RM) {
      ctx.lineWidth = 1.4;
      for (let i = pings.length - 1; i >= 0; i--) {
        const pg = pings[i];
        pg.t += stepDt;
        const k = pg.t / 0.9;
        if (k >= 1) {
          pings.splice(i, 1);
          continue;
        }
        ctx.strokeStyle = `rgba(138, 180, 248, ${(1 - k) * 0.85 * phoneOpacity})`;
        ctx.beginPath();
        ctx.arc(pg.x, pg.y, 2 + k * 18, pg.a - 0.8, pg.a + 0.8);
        ctx.stroke();
      }
    }
  };

  const resize = () => {
    const rawW = hero.clientWidth || window.innerWidth;
    const rawH = hero.clientHeight || window.innerHeight;
    const vp = syncCanvasViewport(cv, ctx, rawW, rawH);
    W = vp.w;
    H = vp.h;
    small = W < 860;

    const hr = hero.getBoundingClientRect();
    const r = devEl.getBoundingClientRect();
    const hasRect = r.width > 0 && r.height > 0;
    const w = Math.max(180, r.width || 300);
    const h = Math.max(360, r.height || 610);
    const rawLeft = r.left - hr.left;
    const rawTop = r.top - hr.top;
    const dx = hasRect && Number.isFinite(rawLeft) ? rawLeft : W * 0.65;
    const dy = hasRect && Number.isFinite(rawTop) ? rawTop : H * 0.16;

    D = {
      x: dx,
      y: dy,
      w,
      h,
      r: Math.min(w * 0.19, 60),
      cx: dx + w / 2,
      cy: dy + h / 2,
    };

    const sp = small ? 22 : 26;
    const g: number[] = [];
    for (let y = sp / 2; y < H; y += sp) {
      for (let x = sp / 2; x < W; x += sp) {
        g.push(x, y, sdf(x, y));
      }
    }
    grid = new Float32Array(g);

    parts = [];
    pings.length = 0;
    const N = Math.round(clamp((D.w * D.h) / 92, 220, 820));
    for (let i = 0; i < N; i++) {
      let x = D.cx;
      let y = D.cy;
      let tries = 0;
      do {
        x = D.x + Math.random() * D.w;
        y = D.y + Math.random() * D.h;
        tries++;
      } while (sdf(x, y) > -6 && tries < 24);
      const [fx, fy] = flowAt(x, y, STATIC_T);
      let px = x - fx * 0.14;
      let py = y - fy * 0.14;
      if (sdf(px, py) > -3) {
        px = x;
        py = y;
      }
      parts.push({ x, y, px, py, vx: fx, vy: fy, c: i % COLS.length });
    }
    buckets = COLS.map((_, ci) => parts.filter((p) => p.c === ci));

    drawFrame(RM ? STATIC_T : performance.now() / 1000, 0);
  };

  RM = watchReducedMotion(reg, (next) => {
    RM = next;
    drawFrame(RM ? STATIC_T : performance.now() / 1000, 0);
  });

  resize();
  bindResizeAndLoad(reg, hero, resize);

  reg.whileVisible(
    hero,
    (t, dt) => {
      if (RM) return;
      drawFrame(t, dt);
    },
    '0px',
  );
}

export function initHeroFade(reg: LifecycleRegistry): void {
  if (!hasFinePointer() || prefersReducedMotion()) return;
  const hero = $<HTMLElement>('#top');
  const title = $<HTMLElement>('.hero__title');
  const chars = $$<HTMLElement>('.hero__line .ch');
  if (!hero || !title || !chars.length) return;

  let centers: Array<[number, number]> = [];
  let box: { l: number; r: number; t: number; b: number } | null = null;
  const cur = chars.map(() => 0);
  let measureTimer = 0;
  let disposed = false;
  let reduced = false;

  const resetChars = () => {
    for (let i = 0; i < chars.length; i++) {
      if (cur[i] !== 0) {
        cur[i] = 0;
        chars[i].style.opacity = '';
      }
    }
  };

  reduced = watchReducedMotion(reg, (next) => {
    reduced = next;
    if (reduced) resetChars();
  });

  const measure = () => {
    if (disposed || reduced) return;
    centers = chars.map((c) => {
      const r = c.getBoundingClientRect();
      return [r.left + r.width / 2 + window.scrollX, r.top + r.height / 2 + window.scrollY];
    });
    const r = title.getBoundingClientRect();
    box = {
      l: r.left + window.scrollX - 80,
      r: r.right + window.scrollX + 80,
      t: r.top + window.scrollY - 60,
      b: r.bottom + window.scrollY + 60,
    };
  };

  const clearMeasureTimer = () => {
    if (measureTimer) {
      window.clearTimeout(measureTimer);
      measureTimer = 0;
    }
  };

  const scheduleMeasure = (delay: number) => {
    clearMeasureTimer();
    measureTimer = window.setTimeout(() => {
      measureTimer = 0;
      measure();
    }, delay);
  };

  const schedulePostEntrance = () => {
    if (document.fonts && document.fonts.ready) {
      document.fonts.ready.then(() => {
        if (!disposed) scheduleMeasure(2200);
      });
    } else {
      scheduleMeasure(2200);
    }
  };

  schedulePostEntrance();
  reg.listen(document, 'app:loaded', schedulePostEntrance);
  reg.listen(window, 'resize', () => scheduleMeasure(140));

  const lastChar = chars[chars.length - 1];
  if (lastChar) {
    reg.listen(lastChar, 'transitionend', (e) => {
      if ('propertyName' in e && e.propertyName === 'transform') {
        measure();
      }
    });
  }

  if (typeof IntersectionObserver !== 'undefined') {
    const io = new IntersectionObserver(
      ([entry]) => {
        if (!entry?.isIntersecting) resetChars();
      },
      { rootMargin: '0px' },
    );
    reg.observe(io, hero);
  }

  reg.whileVisible(
    hero,
    (_, dt) => {
      if (reduced || !centers.length || !box) return;
      const mx = mouse.x + window.scrollX;
      const my = mouse.y + window.scrollY;
      const over = mouse.seen && mx > box.l && mx < box.r && my > box.t && my < box.b;
      for (let i = 0; i < chars.length; i++) {
        const dx = mx - centers[i][0];
        const dy = (my - centers[i][1]) * 1.4;
        const target = over ? Math.exp(-(dx * dx + dy * dy) / 16000) : 0;
        const v = lerpRate(cur[i], target, 9, dt);
        if (Math.abs(v - cur[i]) < 0.002 && v < 0.004) {
          if (cur[i] !== 0) {
            cur[i] = 0;
            chars[i].style.opacity = '';
          }
          continue;
        }
        cur[i] = v;
        chars[i].style.opacity = (1 - v * 0.2).toFixed(3);
      }
    },
    '0px',
  );

  reg.onCleanup(() => {
    disposed = true;
    clearMeasureTimer();
    resetChars();
  });
}
