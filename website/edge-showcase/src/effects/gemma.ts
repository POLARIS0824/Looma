import {
  $,
  $$,
  clamp,
  devicePixelRatioClamped,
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

export function initEmbedding(lang: Lang, reg: LifecycleRegistry): void {
  const sec = $<HTMLElement>('#gemma');
  const pin = $<HTMLElement>('#gemmaPin');
  const cv = $<HTMLCanvasElement>('#embCanvas');
  if (!sec || !pin || !cv) return;
  const ctx = cv.getContext?.('2d');
  if (!ctx) return;

  const MOD = [
    { n: lang === 'zh' ? '英文笔记' : 'English .md', c: '#8ab4f8' },
    { n: lang === 'zh' ? '中文笔记' : '中文笔记', c: '#81c995' },
    { n: lang === 'zh' ? '数学公式' : 'Math & Code', c: '#fdd663' },
    { n: lang === 'zh' ? '双向链接' : '[[Wiki Links]]', c: '#f28b82' },
  ];

  const CONCEPTS =
    lang === 'zh'
      ? ['冷萃咖啡配方', 'R2 双向同步', '余弦向量相似度', '卡片盒笔记法', '安全原子写入', 'ADK 只读助手']
      : ['Cold brew recipe', 'R2 two-way sync', 'Cosine similarity', 'Zettelkasten cards', 'Safe Writes SHA', 'ADK vault agent'];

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

  const DPR = devicePixelRatioClamped();
  const RM = prefersReducedMotion();
  const FINE = hasFinePointer();
  let W = 0;
  let H = 0;
  let mix = 0;
  let yaw = 0;
  const query = { c: 0, t: 0 };

  const resize = () => {
    W = cv.clientWidth || window.innerWidth;
    H = cv.clientHeight || window.innerHeight;
    cv.width = W * DPR;
    cv.height = H * DPR;
    ctx.setTransform(DPR, 0, 0, DPR, 0, 0);
  };
  resize();
  reg.listen(window, 'resize', resize);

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

  reg.whileVisible(
    sec,
    (t, dt) => {
      const r = pin.getBoundingClientRect();
      const p = clamp(-r.top / Math.max(pin.offsetHeight - window.innerHeight, 1), 0, 1);
      mix = lerp(mix, smooth(0.08, 0.45, p), RM ? 1 : 0.1);
      sec.classList.toggle('is-merged', mix > 0.45);

      const wide = W > 860;
      const cx = wide ? W * 0.72 : W * 0.5;
      const cy = wide ? H * 0.5 : H * 0.28;
      const R = Math.min(W * (wide ? 0.21 : 0.34), H * (wide ? 0.31 : 0.2));
      yaw += dt * (0.08 + 0.22 * mix);

      const yw = lerp(
        Math.sin(t * 0.4) * 0.12,
        yaw + (FINE ? (mouse.x / Math.max(window.innerWidth, 1) - 0.5) * 0.55 : 0),
        mix,
      );
      const pt = lerp(
        -0.12,
        -0.3 + (FINE ? (mouse.y / Math.max(window.innerHeight, 1) - 0.5) * 0.28 : 0),
        mix,
      );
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

      if (mix > 0.68) {
        query.t += dt;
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
        CONCEPTS.forEach((n, i) => {
          const c = C[i];
          const y = c[1] - 30 * c[3];
          const tw = ctx.measureText(n).width;
          ctx.fillStyle = `rgba(6, 7, 10, ${a * 0.76})`;
          roundRectPath(ctx, c[0] - tw / 2 - 9, y - 11, tw + 18, 22, 11);
          ctx.fill();
          ctx.fillStyle = `rgba(255, 255, 255, ${a * 0.9})`;
          ctx.fillText(n, c[0], y + 4);
        });
      }
    },
    '0px',
  );
}

export function initGemmaProbe(lang: Lang): void {
  const pills = $$<HTMLButtonElement>('.probe-pill');
  const kwBox = $<HTMLElement>('#probeKeywordBox');
  const semBox = $<HTMLElement>('#probeSemanticBox');
  const note = $<HTMLElement>('#probeExplanation');
  if (!pills.length || !kwBox || !semBox || !note) return;

  const renderProbe = (id: string) => {
    const probe = GEMMA_COPY.probes.find((p) => p.id === id) ?? GEMMA_COPY.probes[0];
    pills.forEach((p) => p.classList.toggle('is-active', p.dataset.probe === probe.id));
    note.textContent = probe.explanation[lang];

    if (probe.keywordHits === 0) {
      kwBox.innerHTML = `<div class="probe-empty">${escapeHtml(GEMMA_COPY.emptyKeyword[lang])}</div>`;
    } else {
      const sample = probe.keywordSample ?? probe.semanticHits[0];
      kwBox.innerHTML = `
        <div class="probe-hit">
          <div>
            <strong>${escapeHtml(sample.path)}</strong>
            <span>${escapeHtml(sample.reason[lang])}</span>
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
    btn.addEventListener('click', () => {
      if (btn.dataset.probe) renderProbe(btn.dataset.probe);
    });
  });
  renderProbe(GEMMA_COPY.probes[0].id);
}

export function initCopyBuildCommand(lang: Lang): void {
  const btn = $<HTMLButtonElement>('#copyBuildBtn');
  if (!btn) return;
  btn.addEventListener('click', () => {
    navigator.clipboard?.writeText(GET_COPY.buildCommand).catch(() => undefined);
    const label = btn.querySelector('span');
    if (label) {
      label.textContent = GET_COPY.copiedLabel[lang];
      window.setTimeout(() => {
        label.textContent = GET_COPY.copyLabel[lang];
      }, 1800);
    }
  });
}
