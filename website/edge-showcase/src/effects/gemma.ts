import {
  $,
  $$,
  clamp,
  easeIO,
  escapeHtml,
  gauss,
  hasFinePointer,
  lerp,
  LifecycleRegistry,
  mouse,
  prefersReducedMotion,
  roundRectPath,
  smooth,
} from '../core/runtime';
import { GEMMA_COPY, GET_COPY, Lang } from '../data/content';
import {
  bindResizeAndLoad,
  lerpRate,
  listenWithReg,
  syncCanvasViewport,
  watchReducedMotion,
} from './motion';

export function initEmbedding(lang: Lang, reg: LifecycleRegistry): void {
  const sec = $<HTMLElement>('#gemma');
  const pin = $<HTMLElement>('#gemmaPin');
  const cv = $<HTMLCanvasElement>('#embCanvas');
  if (!sec || !pin || !cv) return;
  const ctx = cv.getContext?.('2d');
  if (!ctx) return;

  const stickyEl = $<HTMLElement>('.gemma__sticky', pin);
  const copyEl = $<HTMLElement>('.gemma__copy', pin);

  const MOD = [
    { n: lang === 'zh' ? '英文笔记' : 'English .md', c: '#8ab4f8' },
    { n: lang === 'zh' ? '中文笔记' : '中文笔记', c: '#81c995' },
    { n: lang === 'zh' ? '数学公式' : 'Math & Code', c: '#fdd663' },
    { n: lang === 'zh' ? '双向链接' : '[[Wiki Links]]', c: '#f28b82' },
  ];

  const CONCEPTS =
    lang === 'zh'
      ? ['冷萃咖啡配方', 'Git 离线同步', '余弦向量相似度', '卡片写作法', '安全原子写入', 'M3 深色模式']
      : ['Cold brew recipe', 'Git offline sync', 'Cosine similarity', 'Zettelkasten cards', 'Safe Writes SHA', 'Dark M3 theme'];

  const cents = CONCEPTS.map((_, i) => {
    const a = (i / CONCEPTS.length) * Math.PI * 2;
    return [Math.cos(a), i % 2 ? -0.42 : 0.42, Math.sin(a)];
  });

  const SEP = 0.62;
  const pts: Array<{ c: number; m: number; d: number; sep: number[]; mer: number[] }> = [];
  CONCEPTS.forEach((_, c) => {
    MOD.forEach((__, m) => {
      for (let k = 0; k < 8; k++) {
        pts.push({
          c,
          m,
          d: Math.random(),
          sep: [(m - 1.5) * SEP + gauss() * 0.085, gauss() * 0.32, gauss() * 0.085],
          mer: [cents[c][0] + gauss() * 0.12, cents[c][1] + gauss() * 0.12, cents[c][2] + gauss() * 0.12],
        });
      }
    });
  });

  let RM = prefersReducedMotion();
  const FINE = hasFinePointer();
  let W = 0;
  let H = 0;
  let copyRight = 0;
  let copyTop = 0;
  let mix = RM ? 1 : 0;
  let yaw = 0;
  const query = { c: 0, t: 0 };

  const drawGlyph = (m: number, x: number, y: number, s: number) => {
    ctx.beginPath();
    if (m === 0) {
      ctx.rect(x - s, y - s, s * 2, s * 2);
      ctx.fill();
    } else if (m === 1) {
      ctx.lineWidth = Math.max(1, s * 0.55);
      ctx.arc(x, y, s, 0, Math.PI * 2);
      ctx.stroke();
    } else if (m === 2) {
      ctx.moveTo(x - s * 0.9, y - s * 1.1);
      ctx.lineTo(x + s * 1.2, y);
      ctx.lineTo(x - s * 0.9, y + s * 1.1);
      ctx.closePath();
      ctx.fill();
    } else {
      const w = s * 0.5;
      ctx.rect(x - s * 1.2, y - s * 0.6, w, s * 1.2);
      ctx.rect(x - w / 2, y - s * 1.2, w, s * 2.4);
      ctx.rect(x + s * 0.7, y - s * 0.8, w, s * 1.6);
      ctx.fill();
    }
  };

  const computeTargetMix = () => {
    const r = pin.getBoundingClientRect();
    const stickyH = stickyEl?.clientHeight || window.innerHeight || 1;
    const range = Math.max(pin.offsetHeight - stickyH, 1);
    if (r.top <= -range) return 1;
    const p = clamp(-r.top / range, 0, 1);
    return smooth(0.16, 0.56, p);
  };

  const drawFrame = (t: number, dt: number) => {
    if (!W || !H) return;
    if (RM) {
      mix = 1;
      sec.classList.add('is-merged');
    } else {
      const target = computeTargetMix();
      const pinRect = pin.getBoundingClientRect();
      const stickyH = stickyEl?.clientHeight || window.innerHeight || 1;
      if (pinRect.bottom <= stickyH + 24 && target >= 0.99) {
        mix = 1;
      } else {
        mix = lerpRate(mix, target, 10.0, dt);
      }
      sec.classList.toggle('is-merged', mix > 0.5);
    }

    const wide = W > 860;
    const cx = wide ? W * 0.66 : W * 0.5;
    const cy = wide ? H * 0.5 : H * 0.27;
    const R = Math.min(W * (wide ? 0.25 : 0.36), H * (wide ? 0.36 : 0.19));

    const stepDt = RM ? 0 : clamp(dt, 0, 0.05);
    if (!RM) yaw += stepDt * (0.08 + 0.22 * mix);

    const mxNorm = !RM && FINE && mouse.seen ? mouse.x / Math.max(window.innerWidth, 1) - 0.5 : 0;
    const myNorm = !RM && FINE && mouse.seen ? mouse.y / Math.max(window.innerHeight, 1) - 0.5 : 0;
    const yw = RM
      ? 0.42
      : lerp(Math.sin(t * 0.4) * 0.12, yaw + mxNorm * 0.55, mix);
    const pt = RM ? -0.28 : lerp(-0.12, -0.3 + myNorm * 0.28, mix);
    const cyw = Math.cos(yw);
    const syw = Math.sin(yw);
    const cp = Math.cos(pt);
    const sp = Math.sin(pt);

    const proj = (v: number[]): [number, number, number, number] => {
      const X = v[0] * cyw - v[2] * syw;
      let Z = v[0] * syw + v[2] * cyw;
      const Y = v[1] * cp - Z * sp;
      Z = v[1] * sp + Z * cp;
      const f = 4 / (4 + Z);
      return [cx + X * R * f, cy + Y * R * f, Z, f];
    };

    ctx.clearRect(0, 0, W, H);
    ctx.strokeStyle = `rgba(255, 255, 255, ${0.06 + 0.05 * mix})`;
    ctx.lineWidth = 1;
    for (const ax of [
      [1, 0, 0],
      [0, 1, 0],
      [0, 0, 1],
    ]) {
      const a = proj(ax.map((v) => -v * 1.3));
      const b = proj(ax.map((v) => v * 1.3));
      ctx.beginPath();
      ctx.moveTo(a[0], a[1]);
      ctx.lineTo(b[0], b[1]);
      ctx.stroke();
    }

    const P = pts.map((q) => {
      const k = easeIO(clamp(mix * 1.35 - q.d * 0.35, 0, 1));
      const v = [lerp(q.sep[0], q.mer[0], k), lerp(q.sep[1], q.mer[1], k), lerp(q.sep[2], q.mer[2], k)];
      const [x, y, Z, f] = proj(v);
      return { q, x, y, Z, f };
    });
    const C = cents.map(proj);

    if (mix > 0.3) {
      ctx.lineWidth = 1;
      for (const o of P) {
        const c = C[o.q.c];
        ctx.strokeStyle = `rgba(255, 255, 255, ${(mix - 0.3) * 0.16})`;
        ctx.beginPath();
        ctx.moveTo(o.x, o.y);
        ctx.lineTo(c[0], c[1]);
        ctx.stroke();
      }
    }

    if (!RM && mix > 0.68) {
      query.t += stepDt;
      if (query.t > 2.6) {
        query.t = 0;
        query.c = (query.c + 1 + Math.floor(Math.random() * 4)) % CONCEPTS.length;
      }
      const a = Math.sin(clamp(query.t / 2.6, 0, 1) * Math.PI);
      const group = P.filter((o) => o.q.c === query.c);
      const src = group.find((o) => o.q.m === 0);
      if (src) {
        ctx.lineWidth = 1.4;
        for (const o of group) {
          if (o === src) continue;
          ctx.strokeStyle = `rgba(255, 255, 255, ${a * 0.55})`;
          ctx.beginPath();
          ctx.moveTo(src.x, src.y);
          ctx.lineTo(o.x, o.y);
          ctx.stroke();
        }
        ctx.beginPath();
        ctx.arc(src.x, src.y, 10 + a * 6, 0, Math.PI * 2);
        ctx.strokeStyle = `rgba(138, 180, 248, ${a * 0.8})`;
        ctx.stroke();
      }
    }

    P.sort((a, b) => b.Z - a.Z);
    for (const o of P) {
      const col = MOD[o.q.m].c;
      ctx.fillStyle = col;
      ctx.strokeStyle = col;
      ctx.globalAlpha = clamp(0.45 + (1 - o.Z) * 0.4, 0.25, 1);
      drawGlyph(o.q.m, o.x, o.y, 4.2 * o.f);
    }
    ctx.globalAlpha = 1;

    ctx.font = '500 12px "Google Sans Flex", "Noto Sans SC", sans-serif';
    ctx.textAlign = 'center';
    if (mix < 0.6) {
      ctx.fillStyle = `rgba(255, 255, 255, ${(1 - mix / 0.6) * 0.72})`;
      MOD.forEach((m, i) => {
        const q = proj([(i - 1.5) * SEP, 0.72, 0]);
        ctx.fillText(m.n, q[0], q[1] + 16);
      });
    }

    if (mix > 0.52) {
      const a = (mix - 0.52) / 0.48;
      const minX = wide ? Math.min(W - 140, Math.max(W * 0.43, copyRight + 16)) : 10;
      const maxX = Math.max(minX + 60, W - 10);
      const minY = wide ? 88 : 66;
      const maxY = wide ? Math.max(minY + 100, H - 24) : Math.max(minY + 90, copyTop - 16);
      const pillH = 22;
      const minGapY = 26;

      const pills = CONCEPTS.map((name, i) => {
        const c = C[i];
        const w = ctx.measureText(name).width + 18;
        const halfW = w / 2;
        const x = clamp(c[0], minX + halfW, Math.max(minX + halfW, maxX - halfW));
        const y = clamp(c[1] - 42 * c[3], minY + pillH / 2, maxY - pillH / 2);
        return { name, x, y, w, z: c[2] };
      });

      // Resolve vertical collisions among horizontally overlapping pills so labels stay legible.
      const byY = [...pills].sort((p, q) => p.y - q.y);
      for (let pass = 0; pass < 3; pass++) {
        for (let i = 1; i < byY.length; i++) {
          for (let j = i - 1; j >= 0; j--) {
            const top = byY[j];
            const bot = byY[i];
            const xOverlap = Math.abs(bot.x - top.x) < (bot.w + top.w) / 2 + 6;
            if (!xOverlap) continue;
            const dy = bot.y - top.y;
            if (dy < minGapY) {
              bot.y = top.y + minGapY;
            }
          }
        }
        for (let i = byY.length - 1; i >= 0; i--) {
          byY[i].y = clamp(byY[i].y, minY + pillH / 2, maxY - pillH / 2);
          for (let j = i - 1; j >= 0; j--) {
            const top = byY[j];
            const bot = byY[i];
            const xOverlap = Math.abs(bot.x - top.x) < (bot.w + top.w) / 2 + 6;
            if (!xOverlap) continue;
            if (bot.y - top.y < minGapY) {
              top.y = Math.max(minY + pillH / 2, bot.y - minGapY);
            }
          }
        }
      }

      // Render back-to-front by cluster depth.
      pills.sort((p, q) => q.z - p.z);
      for (const pill of pills) {
        ctx.fillStyle = `rgba(6, 7, 10, ${a * 0.78})`;
        roundRectPath(ctx, pill.x - pill.w / 2, pill.y - pillH / 2, pill.w, pillH, 11);
        ctx.fill();
        ctx.fillStyle = `rgba(255, 255, 255, ${a * 0.92})`;
        ctx.fillText(pill.name, pill.x, pill.y + 4);
      }
    }
  };

  const resize = () => {
    const vp = syncCanvasViewport(cv, ctx, cv.clientWidth || window.innerWidth, cv.clientHeight || window.innerHeight);
    W = vp.w;
    H = vp.h;
    if (copyEl) {
      const cr = copyEl.getBoundingClientRect();
      const cvr = cv.getBoundingClientRect();
      copyRight = cr.width > 0 ? cr.right - cvr.left : W * 0.42;
      copyTop = cr.height > 0 ? cr.top - cvr.top : H * 0.56;
    } else {
      copyRight = W * 0.42;
      copyTop = H * 0.56;
    }
    drawFrame(RM ? 0 : performance.now() / 1000, 0);
  };

  RM = watchReducedMotion(reg, (next) => {
    RM = next;
    drawFrame(RM ? 0 : performance.now() / 1000, 0);
  });

  resize();
  bindResizeAndLoad(reg, cv, resize);

  if (typeof IntersectionObserver !== 'undefined') {
    const io = new IntersectionObserver(
      ([entry]) => {
        if (!entry?.isIntersecting && !RM) {
          mix = computeTargetMix();
          sec.classList.toggle('is-merged', mix > 0.5);
        }
      },
      { rootMargin: '0px' },
    );
    io.observe(pin);
    reg.onCleanup(() => io.disconnect());
  }

  reg.whileVisible(
    pin,
    (t, dt) => {
      if (RM) return;
      drawFrame(t, dt);
    },
    '0px',
  );
}

export function initGemmaProbe(lang: Lang, reg?: LifecycleRegistry): void {
  const pills = $$<HTMLButtonElement>('.probe-pill');
  const kwBox = $<HTMLElement>('#probeKeywordBox');
  const semBox = $<HTMLElement>('#probeSemanticBox');
  const note = $<HTMLElement>('#probeExplanation');
  if (!pills.length || !kwBox || !semBox || !note) return;

  const renderProbe = (id: string) => {
    const probe = GEMMA_COPY.probes.find((p) => p.id === id) ?? GEMMA_COPY.probes[0];
    pills.forEach((p) => {
      const active = p.dataset.probe === probe.id;
      p.classList.toggle('is-active', active);
      p.setAttribute('aria-pressed', String(active));
    });
    note.textContent = probe.explanation[lang];

    if (probe.keywordHits === 0) {
      kwBox.innerHTML = `<div class="probe-empty">${escapeHtml(GEMMA_COPY.emptyKeyword[lang])}</div>`;
    } else {
      const first = probe.keywordSample ?? probe.semanticHits[0];
      kwBox.innerHTML = `
        <div class="probe-hit">
          <div>
            <strong>${escapeHtml(first.path)}</strong>
            <span>${escapeHtml(first.reason[lang])}</span>
          </div>
          <span class="probe-score">${lang === 'zh' ? '精确词命中' : '1 keyword'}</span>
        </div>`;
    }

    semBox.innerHTML = probe.semanticHits
      .map(
        (h) => `
        <div class="probe-hit">
          <div>
            <strong>${escapeHtml(h.path)}</strong>
            <span>${escapeHtml(h.reason[lang])}</span>
          </div>
          <span class="probe-score">${escapeHtml(h.score)}</span>
        </div>`,
      )
      .join('');
  };

  pills.forEach((btn) => {
    listenWithReg(reg, btn, 'click', () => {
      if (btn.dataset.probe) renderProbe(btn.dataset.probe);
    });
  });
  renderProbe(GEMMA_COPY.probes[0].id);
}

async function copyTextWithFallback(value: string): Promise<boolean> {
  if (typeof navigator !== 'undefined' && navigator.clipboard && typeof navigator.clipboard.writeText === 'function') {
    try {
      await navigator.clipboard.writeText(value);
      return true;
    } catch {
      // Fall through to legacy textarea selection copy.
    }
  }
  if (typeof document === 'undefined' || !document.body) return false;
  const ta = document.createElement('textarea');
  ta.value = value;
  ta.setAttribute('readonly', '');
  ta.style.position = 'fixed';
  ta.style.left = '-9999px';
  ta.style.opacity = '0';
  document.body.appendChild(ta);
  ta.select();
  let ok = false;
  try {
    ok = typeof document.execCommand === 'function' && document.execCommand('copy');
  } catch {
    ok = false;
  } finally {
    ta.remove();
  }
  return ok;
}

export function initCopyBuildCommand(lang: Lang, reg?: LifecycleRegistry): void {
  const btn = $<HTMLButtonElement>('#copyBuildBtn');
  if (!btn) return;
  let resetTimer = 0;
  let disposed = false;

  listenWithReg(reg, btn, 'click', () => {
    void copyTextWithFallback(GET_COPY.buildCommand).then((ok) => {
      if (disposed || !ok) return;
      if (resetTimer) {
        window.clearTimeout(resetTimer);
        resetTimer = 0;
      }
      const label = btn.querySelector('span');
      if (label) {
        label.textContent = GET_COPY.copiedLabel[lang];
        resetTimer = window.setTimeout(() => {
          resetTimer = 0;
          if (!disposed) {
            label.textContent = GET_COPY.copyLabel[lang];
          }
        }, 1800);
      }
    });
  });

  reg?.onCleanup(() => {
    disposed = true;
    if (resetTimer) {
      window.clearTimeout(resetTimer);
      resetTimer = 0;
    }
  });
}
