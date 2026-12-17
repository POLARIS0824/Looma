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
import { VAULT_CONSTELLATION_NODES } from '../data/content';

export function initConstellation(reg: LifecycleRegistry): void {
  const host = $<HTMLElement>('#fViz');
  const cv = $<HTMLCanvasElement>('#fCanvas');
  if (!host || !cv) return;
  const ctx = cv.getContext?.('2d');
  if (!ctx) return;

  const KIND: Record<string, { c: string; d: string; p?: Path2D }> = {
    md: { c: '#8ab4f8', d: 'M14 2H6c-1.1 0-2 .9-2 2v16c0 1.1.9 2 2 2h12c1.1 0 2-.9 2-2V8l-6-6zm2 16H8v-2h8v2zm0-4H8v-2h8v2zm-3-5V3.5L18.5 9H13z' },
    math: { c: '#fdd663', d: 'M18 4H6v2l6.5 6L6 18v2h12v-3h-7l5-5-5-5h7V4z' },
    wiki: { c: '#81c995', d: 'M3.9 12c0-1.7 1.4-3.1 3.1-3.1h4V7H7c-2.8 0-5 2.2-5 5s2.2 5 5 5h4v-1.9H7c-1.7 0-3.1-1.4-3.1-3.1zM8 13h8v-2H8v2zm9-6h-4v1.9h4c1.7 0 3.1 1.4 3.1 3.1s-1.4 3.1-3.1 3.1h-4V17h4c2.8 0 5-2.2 5-5s-2.2-5-5-5z' },
    task: { c: '#78d9ec', d: 'M19 3H5c-1.1 0-2 .9-2 2v14c0 1.1.9 2 2 2h14c1.1 0 2-.9 2-2V5c0-1.1-.9-2-2-2zm-9 14-5-5 1.4-1.4L10 14.2l7.6-7.6L19 8l-9 9z' },
    book: { c: '#d7aefb', d: 'M18 2H6c-1.1 0-2 .9-2 2v16c0 1.1.9 2 2 2h12c1.1 0 2-.9 2-2V4c0-1.1-.9-2-2-2zM6 4h5v8l-2.5-1.5L6 12V4z' },
    tag: { c: '#f6aea9', d: 'M21.4 11.6l-9-9C12 2.2 11.5 2 11 2H4c-1.1 0-2 .9-2 2v7c0 .5.2 1.1.6 1.4l9 9c.4.4.9.6 1.4.6.5 0 1.1-.2 1.4-.6l7-7c.4-.4.6-.9.6-1.4s-.2-1-.6-1.4zM5.5 7C4.7 7 4 6.3 4 5.5S4.7 4 5.5 4 7 4.7 7 5.5 6.3 7 5.5 7z' },
  };
  if (typeof Path2D !== 'undefined') {
    for (const k of Object.values(KIND)) k.p = new Path2D(k.d);
  }

  const rings = [
    { r: 0.5, tilt: 1.05, sp: 0.14, off: 0 },
    { r: 0.8, tilt: -0.78, sp: -0.09, off: 0.7 },
    { r: 1.06, tilt: 0.42, sp: 0.06, off: 1.9 },
  ];
  const perRing = [0, 0, 0];
  VAULT_CONSTELLATION_NODES.forEach((_, i) => {
    perRing[i % 3]++;
  });
  const seen = [0, 0, 0];
  const nodes = VAULT_CONSTELLATION_NODES.map(([label, kind], i) => {
    const k = i % 3;
    const j = seen[k]++;
    return {
      label,
      kind,
      ring: rings[k],
      th: (j / perRing[k]) * Math.PI * 2 + rings[k].off,
      ph: Math.random(),
    };
  });

  const dust = Array.from({ length: 280 }, () => {
    const u = Math.random() * 2 - 1;
    const th = Math.random() * Math.PI * 2;
    const rr = 1.1 + Math.random() * 0.55;
    const s = Math.sqrt(1 - u * u);
    return [Math.cos(th) * s * rr, u * rr, Math.sin(th) * s * rr];
  });

  const DPR = devicePixelRatioClamped();
  const RM = prefersReducedMotion();
  const FINE = hasFinePointer();
  let W = 0;
  let H = 0;
  let yaw = 0;
  let pitch = 0;

  const resize = () => {
    W = host.clientWidth || 500;
    H = host.clientHeight || 460;
    cv.width = W * DPR;
    cv.height = H * DPR;
    ctx.setTransform(DPR, 0, 0, DPR, 0, 0);
  };
  resize();
  reg.listen(window, 'resize', resize);

  const proj = (x: number, y: number, z: number, R: number): [number, number, number, number] => {
    const cy = Math.cos(yaw);
    const sy = Math.sin(yaw);
    const cx = Math.cos(pitch);
    const sx = Math.sin(pitch);
    const X = x * cy - z * sy;
    let Z = x * sy + z * cy;
    const Y = y * cx - Z * sx;
    Z = y * sx + Z * cx;
    const f = 3.4 / (3.4 + Z);
    return [W / 2 + X * R * f, H / 2 + Y * R * f, Z, f];
  };

  reg.whileVisible(host, (t, dt) => {
    const r = host.getBoundingClientRect();
    const tx = FINE ? ((mouse.x - (r.left + r.width / 2)) / Math.max(r.width, 1)) * 0.45 : 0;
    const ty = FINE ? ((mouse.y - (r.top + r.height / 2)) / Math.max(r.height, 1)) * 0.28 : 0;
    yaw = lerp(yaw, tx, 0.05);
    pitch = lerp(pitch, -0.3 + ty, 0.05);

    ctx.clearRect(0, 0, W, H);
    const R = Math.min(W * 0.4, H * 0.43);

    ctx.fillStyle = '#bfefff';
    for (const d of dust) {
      const a = t * 0.03;
      const x = d[0] * Math.cos(a) - d[2] * Math.sin(a);
      const z = d[0] * Math.sin(a) + d[2] * Math.cos(a);
      const [px, py, Z, f] = proj(x, d[1], z, R);
      ctx.globalAlpha = clamp(0.08 + (1 - Z) * 0.16, 0.04, 0.32);
      ctx.fillRect(px, py, 1.3 * f, 1.3 * f);
    }
    ctx.globalAlpha = 1;

    for (const ring of rings) {
      ctx.beginPath();
      for (let k = 0; k <= 64; k++) {
        const th = (k / 64) * Math.PI * 2;
        const [px, py] = proj(
          Math.cos(th) * ring.r,
          Math.sin(th) * ring.r * Math.sin(ring.tilt),
          Math.sin(th) * ring.r * Math.cos(ring.tilt),
          R,
        );
        if (k) ctx.lineTo(px, py);
        else ctx.moveTo(px, py);
      }
      ctx.strokeStyle = 'rgba(129, 201, 149, 0.14)';
      ctx.lineWidth = 1;
      ctx.stroke();
    }

    const P = nodes
      .map((n) => {
        n.th += n.ring.sp * dt * (RM ? 0 : 1);
        const x = Math.cos(n.th) * n.ring.r;
        const s = Math.sin(n.th) * n.ring.r;
        const [px, py, Z, f] = proj(x, s * Math.sin(n.ring.tilt), s * Math.cos(n.ring.tilt), R);
        return { n, px, py, Z, f };
      })
      .sort((a, b) => b.Z - a.Z);

    ctx.lineWidth = 1;
    for (let i = 0; i < P.length; i++) {
      for (let j = i + 1; j < P.length; j++) {
        const a = P[i];
        const b = P[j];
        const d = Math.hypot(a.px - b.px, a.py - b.py);
        if (d < R * 0.42) {
          ctx.strokeStyle = `rgba(160, 230, 200, ${(1 - d / (R * 0.42)) * 0.18})`;
          ctx.beginPath();
          ctx.moveTo(a.px, a.py);
          ctx.lineTo(b.px, b.py);
          ctx.stroke();
        }
      }
    }

    for (const p of P) {
      const depth = clamp(1 - (p.Z + 1) / 2, 0.15, 1);
      ctx.strokeStyle = `rgba(129, 201, 149, ${0.06 + depth * 0.16})`;
      ctx.beginPath();
      ctx.moveTo(p.px, p.py);
      ctx.lineTo(W / 2, H / 2);
      ctx.stroke();

      const k = (t * 0.35 + p.n.ph) % 1;
      const qx = lerp(p.px, W / 2, k);
      const qy = lerp(p.py, H / 2, k);
      ctx.fillStyle = KIND[p.n.kind].c;
      ctx.globalAlpha = (1 - k) * depth;
      ctx.beginPath();
      ctx.arc(qx, qy, 2.2, 0, Math.PI * 2);
      ctx.fill();
      ctx.globalAlpha = 1;
    }

    const big = W > 640;
    const base = big ? 22 : 17;
    ctx.font = `500 ${big ? 13 : 11.5}px 'Google Sans Flex', 'Noto Sans SC', sans-serif`;
    ctx.textBaseline = 'middle';

    for (const p of P) {
      const kind = KIND[p.n.kind];
      const depth = clamp(1 - (p.Z + 1) / 2, 0.2, 1);
      const s = base * p.f;
      ctx.globalAlpha = 0.32 + depth * 0.68;
      roundRectPath(ctx, p.px - s / 2, p.py - s / 2, s, s, s * 0.3);
      ctx.fillStyle = kind.c;
      ctx.fill();

      if (kind.p) {
        const ic = s * 0.66;
        ctx.save();
        ctx.translate(p.px - ic / 2, p.py - ic / 2);
        ctx.scale(ic / 24, ic / 24);
        ctx.fillStyle = '#00303a';
        ctx.fill(kind.p);
        ctx.restore();
      }

      const front = big ? -0.05 : -0.68;
      if (p.Z < front) {
        ctx.globalAlpha = clamp((front - p.Z) * 2.4, 0, 0.92);
        ctx.fillStyle = '#e8fff1';
        const tw = ctx.measureText(p.n.label).width;
        const gap = s * 0.5 + 8;
        let right = p.px > W / 2;
        if (right && p.px + gap + tw > W - 6) right = false;
        if (!right && p.px - gap - tw < 6) right = true;
        ctx.textAlign = right ? 'left' : 'right';
        ctx.fillText(p.n.label, p.px + (right ? gap : -gap), p.py);
      }
    }
    ctx.globalAlpha = 1;
  });
}

export function initStackCards(reg: LifecycleRegistry): void {
  const stack = $<HTMLElement>('.f-stack');
  const cards = $$<HTMLElement>('.f-card');
  if (!stack || cards.length < 2) return;

  let styled = false;
  reg.whileVisible(stack, () => {
    if (window.innerWidth <= 860 || prefersReducedMotion()) {
      if (styled) {
        cards.forEach((c) => {
          c.style.transform = '';
          c.style.filter = '';
        });
        styled = false;
      }
      return;
    }
    styled = true;
    for (let i = 0; i < cards.length - 1; i++) {
      const a = cards[i].getBoundingClientRect();
      const b = cards[i + 1].getBoundingClientRect();
      const p = clamp(1 - (b.top - a.top) / Math.max(a.height, 1), 0, 1);
      cards[i].style.transform = `scale(${(1 - p * 0.055).toFixed(4)})`;
      cards[i].style.filter = `brightness(${(1 - p * 0.32).toFixed(3)})`;
    }
  });
}
