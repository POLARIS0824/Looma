import {
  $,
  $$,
  clamp,
  devicePixelRatioClamped,
  hasFinePointer,
  lerp,
  LifecycleRegistry,
  mouse,
  prefersReducedMotion,
  roundRectPath,
} from '../core/runtime';

export function initHeroCanvas(reg: LifecycleRegistry): void {
  const hero = $<HTMLElement>('#top');
  const cv = $<HTMLCanvasElement>('#heroCanvas');
  const devEl = $<HTMLElement>('#heroDevice');
  if (!hero || !cv || !devEl) return;

  const ctx = cv.getContext?.('2d');
  if (!ctx) return;

  const COLS = ['#258bfd', '#4285f4', '#8ab4f8', '#19b94e', '#81c995', '#fec911', '#fa4438'];
  const DPR = devicePixelRatioClamped();
  let W = 0;
  let H = 0;
  let D = { x: 0, y: 0, w: 300, h: 600, r: 48, cx: 150, cy: 300 };
  let grid = new Float32Array(0);
  let parts: Array<{ x: number; y: number; vx: number; vy: number; c: number }> = [];
  let buckets: Array<typeof parts> = [];
  let small = false;
  const pings: Array<{ x: number; y: number; a: number; t: number }> = [];

  const A1 = 0.017;
  const B1 = 0.013;
  const C1 = 0.009;
  const C2 = 0.006;
  const FLOW = 2400;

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

  const resize = () => {
    W = hero.clientWidth || window.innerWidth;
    H = hero.clientHeight || window.innerHeight;
    small = W < 860;
    cv.width = W * DPR;
    cv.height = H * DPR;
    ctx.setTransform(DPR, 0, 0, DPR, 0, 0);

    const hr = hero.getBoundingClientRect();
    const r = devEl.getBoundingClientRect();
    const w = Math.max(180, r.width || 300);
    const h = Math.max(360, r.height || 610);
    D = {
      x: r.left - hr.left || W * 0.65,
      y: r.top - hr.top || H * 0.16,
      w,
      h,
      r: Math.min(w * 0.19, 60),
      cx: (r.left - hr.left || W * 0.65) + w / 2,
      cy: (r.top - hr.top || H * 0.16) + h / 2,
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
      parts.push({ x, y, vx: 0, vy: 0, c: i % COLS.length });
    }
    buckets = COLS.map((_, ci) => parts.filter((p) => p.c === ci));
  };

  resize();
  reg.listen(window, 'resize', resize);

  // Animate embedded vector counter subtly while visible
  const roVectors = $<HTMLElement>('#roTokens');
  let vecCount = 768;
  if (roVectors) {
    reg.interval(() => {
      const jitter = Math.floor(Math.random() * 5) - 2;
      vecCount = Math.max(768, 768 + jitter * 0);
      roVectors.textContent = `${vecCount}-dim`;
    }, 1800);
  }

  const RM = prefersReducedMotion();
  const FINE = hasFinePointer();

  reg.whileVisible(
    hero,
    (t, dt) => {
      const stepDt = RM ? 0 : dt;
      ctx.clearRect(0, 0, W, H);
      const hr = hero.getBoundingClientRect();
      const mx = mouse.x - hr.left;
      const my = mouse.y - hr.top;
      const ringR = (t * 110) % 1000;
      const ringFade = 1 - ringR / 1000;

      // Ambient dot grid + expanding privacy sonar ring
      ctx.fillStyle = '#ffffff';
      for (let i = 0; i < grid.length; i += 3) {
        const s = grid[i + 2];
        if (s < 6) continue;
        const x = grid[i];
        const y = grid[i + 1];
        let a = 0.07;
        const dm = (x - mx) * (x - mx) + (y - my) * (y - my);
        if (dm < 90000) a += 0.52 * Math.exp(-dm / 14000);
        const dr = Math.abs(s - ringR);
        if (dr < 46) a += 0.25 * (1 - dr / 46) * ringFade;
        ctx.globalAlpha = a > 0.85 ? 0.85 : a;
        ctx.fillRect(x - 0.8, y - 0.8, 1.6, 1.6);
      }
      ctx.globalAlpha = 1;

      // Phone silhouette container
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

      // Divergence-free flow trapped inside device SDF
      const inside = sdf(mx, my) < 0;
      const damp = Math.exp(-1.15 * stepDt);
      ctx.save();
      roundRectPath(ctx, D.x, D.y, D.w, D.h, D.r);
      ctx.clip();
      ctx.globalCompositeOperation = 'lighter';
      ctx.lineCap = 'round';
      ctx.lineWidth = small ? 1.4 : 1.8;
      ctx.globalAlpha = small ? 0.34 : 0.9;

      for (let ci = 0; ci < buckets.length; ci++) {
        ctx.strokeStyle = COLS[ci];
        ctx.beginPath();
        for (const p of buckets[ci]) {
          const X = p.x - D.x;
          const Y = p.y - D.y;
          const s1 = Math.sin(X * A1 + t * 0.5);
          const c1 = Math.cos(X * A1 + t * 0.5);
          const s2 = Math.sin(Y * B1 - t * 0.35);
          const c2 = Math.cos(Y * B1 - t * 0.35);
          const c3 = Math.cos((X + Y) * C1 + t * 0.25);
          const c4 = Math.cos((X - Y) * C2 - t * 0.3);
          const dPx = A1 * c1 * c2 + 0.6 * C1 * c3 + 0.4 * C2 * c4;
          const dPy = -B1 * s1 * s2 + 0.6 * C1 * c3 - 0.4 * C2 * c4;
          const fx = dPy * FLOW;
          const fy = -dPx * FLOW;

          p.vx += (fx - p.vx) * 1.6 * stepDt + (Math.random() - 0.5) * 28 * stepDt;
          p.vy += (fy - p.vy) * 1.6 * stepDt + (Math.random() - 0.5) * 28 * stepDt;

          if (inside && FINE) {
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
          p.x += p.vx * stepDt;
          p.y += p.vy * stepDt;

          const dist = sdf(p.x, p.y);
          if (dist > -3) {
            const [nx, ny] = normal(p.x, p.y);
            p.x -= nx * (dist + 3);
            p.y -= ny * (dist + 3);
            const vn = p.vx * nx + p.vy * ny;
            if (vn > 0) {
              p.vx -= 2 * vn * nx;
              p.vy -= 2 * vn * ny;
              if (vn > 22 && pings.length < 32 && Math.random() < 0.28) {
                pings.push({ x: p.x + nx * 3, y: p.y + ny * 3, a: Math.atan2(ny, nx), t: 0 });
              }
            }
          }

          ctx.moveTo(p.x - p.vx * 0.2, p.y - p.vy * 0.2);
          ctx.lineTo(p.x + 0.01, p.y);
        }
        ctx.stroke();
      }
      ctx.restore();

      ctx.lineWidth = 1.4;
      for (let i = pings.length - 1; i >= 0; i--) {
        const pg = pings[i];
        pg.t += stepDt;
        const k = pg.t / 0.9;
        if (k >= 1) {
          pings.splice(i, 1);
          continue;
        }
        ctx.strokeStyle = `rgba(138, 180, 248, ${(1 - k) * 0.85})`;
        ctx.beginPath();
        ctx.arc(pg.x, pg.y, 2 + k * 18, pg.a - 0.8, pg.a + 0.8);
        ctx.stroke();
      }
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

  const measure = () => {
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

  reg.timeout(measure, 1200);
  reg.listen(document, 'app:loaded', () => reg.timeout(measure, 900));
  reg.listen(window, 'resize', () => reg.timeout(measure, 100));

  reg.whileVisible(
    hero,
    () => {
      if (!centers.length || !box) return;
      const mx = mouse.x + window.scrollX;
      const my = mouse.y + window.scrollY;
      const over = mouse.seen && mx > box.l && mx < box.r && my > box.t && my < box.b;
      for (let i = 0; i < chars.length; i++) {
        const dx = mx - centers[i][0];
        const dy = (my - centers[i][1]) * 1.4;
        const target = over ? Math.exp(-(dx * dx + dy * dy) / 16000) : 0;
        const v = lerp(cur[i], target, 0.14);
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
}
