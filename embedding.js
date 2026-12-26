// Port of website/edge-showcase/src/effects/gemma.ts (initEmbedding)
// Zero-allocation per-frame hot path + smart DPR + inactive-slide pause + Safari <14 compatibility.
(() => {
  const sec = document.querySelector(".gemma-slide");
  const cv = document.getElementById("embCanvas");
  if (!sec || !cv) return;
  const ctx = cv.getContext && cv.getContext("2d");
  if (!ctx) return;

  const copyEl = sec.querySelector(".gemma__copy");

  const clamp = (v, a, b) => (v < a ? a : v > b ? b : v);
  const lerp = (a, b, t) => a + (b - a) * t;
  const smooth = (a, b, v) => {
    const t = clamp((v - a) / (b - a), 0, 1);
    return t * t * (3 - 2 * t);
  };
  const easeIO = (t) => (t < 0.5 ? 4 * t * t * t : 1 - Math.pow(-2 * t + 2, 3) / 2);
  const lerpRate = (cur, target, rate, dt) => {
    const clampedDt = clamp(dt, 0, 0.05);
    if (clampedDt <= 0) return cur;
    return lerp(cur, target, 1 - Math.exp(-rate * clampedDt));
  };
  const roundRectPath = (c, x, y, w, h, r) => {
    c.beginPath();
    if (typeof c.roundRect === "function") {
      c.roundRect(x, y, w, h, r);
      return;
    }
    const rr = Math.max(0, Math.min(r, w / 2, h / 2));
    c.moveTo(x + rr, y);
    c.arcTo(x + w, y, x + w, y + h, rr);
    c.arcTo(x + w, y + h, x, y + h, rr);
    c.arcTo(x, y + h, x, y, rr);
    c.arcTo(x, y, x + w, y, rr);
    c.closePath();
  };

  const isRender = /[?&]mode=render(?:&|$)/.test(location.search);
  let seed = 20261225;
  const rand = () => {
    if (!isRender) return Math.random();
    seed = (seed * 1664525 + 1013904223) >>> 0;
    return seed / 4294967296;
  };
  const gaussR = () => {
    let u = 0;
    let v = 0;
    while (!u) u = rand();
    while (!v) v = rand();
    return Math.sqrt(-2 * Math.log(u)) * Math.cos(2 * Math.PI * v);
  };

  const MOD = [
    { n: "英文笔记", c: "#8ab4f8" },
    { n: "中文笔记", c: "#81c995" },
    { n: "数学公式", c: "#fdd663" },
    { n: "双向链接", c: "#f28b82" },
  ];

  const CONCEPTS = [
    "冷萃咖啡配方",
    "Git 离线同步",
    "余弦向量相似度",
    "卡片写作法",
    "安全原子写入",
    "M3 深色模式",
  ];

  const cents = CONCEPTS.map((_, i) => {
    const a = (i / CONCEPTS.length) * Math.PI * 2;
    return [Math.cos(a), i % 2 ? -0.42 : 0.42, Math.sin(a)];
  });

  const SEP = 0.62;
  const pts = [];
  CONCEPTS.forEach((_, c) => {
    MOD.forEach((__, m) => {
      for (let k = 0; k < 8; k++) {
        pts.push({
          c,
          m,
          d: rand(),
          sep0: (m - 1.5) * SEP + gaussR() * 0.085,
          sep1: gaussR() * 0.32,
          sep2: gaussR() * 0.085,
          mer0: cents[c][0] + gaussR() * 0.12,
          mer1: cents[c][1] + gaussR() * 0.12,
          mer2: cents[c][2] + gaussR() * 0.12,
        });
      }
    });
  });

  // Pre-allocated frame buffers (zero GC churn at 60–180 Hz)
  const P = pts.map((q) => ({ q, x: 0, y: 0, Z: 0, f: 1 }));
  const C = cents.map(() => ({ x: 0, y: 0, Z: 0, f: 1 }));
  const pills = CONCEPTS.map((name) => ({ name, x: 0, y: 0, w: 0, z: 0 }));
  const byY = pills.slice();
  const groupBuf = [];
  const tmpA = { x: 0, y: 0, Z: 0, f: 1 };
  const tmpB = { x: 0, y: 0, Z: 0, f: 1 };
  const AXES = [
    [-1.3, 0, 0, 1.3, 0, 0],
    [0, -1.3, 0, 0, 1.3, 0],
    [0, 0, -1.3, 0, 0, 1.3],
  ];
  const sortByZ = (a, b) => b.Z - a.Z;
  const sortPillZ = (p, q) => q.z - p.z;
  const sortByY = (p, q) => p.y - q.y;

  const W = 1920;
  const H = 1080;
  const S = 1.32;
  const CX = W * 0.66;
  const CY = H * 0.5;
  const R = Math.min(W * 0.25, H * 0.36);
  const FONT_STR = `500 ${Math.round(12 * S)}px "GSF", "NotoSC", "Microsoft YaHei", "PingFang SC", sans-serif`;

  const finePointer =
    typeof window.matchMedia === "function" && window.matchMedia("(pointer: fine)").matches;
  const mqReduce =
    typeof window.matchMedia === "function" ? window.matchMedia("(prefers-reduced-motion: reduce)") : null;
  let RM = isRender || Boolean(mqReduce && mqReduce.matches);

  const mouse = { x: window.innerWidth / 2, y: window.innerHeight / 2, seen: false };
  window.addEventListener(
    "pointermove",
    (e) => {
      mouse.x = e.clientX;
      mouse.y = e.clientY;
      mouse.seen = true;
    },
    { passive: true },
  );

  let copyRight = 810;
  let pillWidthsDirty = true;
  let canvasDirty = false;
  let curDpr = 0;

  const updateCopyRight = () => {
    if (!copyEl) return;
    copyRight = copyEl.offsetLeft + copyEl.offsetWidth;
  };
  const measurePills = () => {
    ctx.font = FONT_STR;
    for (let i = 0; i < pills.length; i++) {
      pills[i].w = ctx.measureText(pills[i].name).width + 20 * S;
    }
    pillWidthsDirty = false;
  };
  const syncCanvas = () => {
    const rawDpr = window.devicePixelRatio || 1;
    const stageScale = Math.min(window.innerWidth / W, window.innerHeight / H);
    // Match actual physical pixels on screen (saves ~55% RAM on 1280×720 Retina while staying razor-sharp on 1080p/4K)
    const dpr = Math.max(1, Math.min(rawDpr, stageScale * rawDpr, 2));
    if (dpr !== curDpr) {
      curDpr = dpr;
      cv.width = Math.round(W * dpr);
      cv.height = Math.round(H * dpr);
      ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
      pillWidthsDirty = true;
    }
    updateCopyRight();
    if (pillWidthsDirty) measurePills();
    canvasDirty = false;
  };

  const CYCLE = 13.2;
  const computeTargetMix = (tLocal) => {
    const local = tLocal % CYCLE;
    if (local < 1.8) return 0;
    if (local < 3.4) return smooth(1.8, 3.4, local);
    if (local < 11.4) return 1;
    if (local < 12.8) return 1 - smooth(11.4, 12.8, local);
    return 0;
  };

  let mix = RM ? 1 : 0;
  let yaw = 0;
  let elapsed = 0;
  let lastMerged = null;
  const query = { c: 0, t: 0 };

  const drawGlyph = (m, x, y, s) => {
    ctx.beginPath();
    if (m === 0) {
      ctx.rect(x - s, y - s, s * 2, s * 2);
      ctx.fill();
    } else if (m === 1) {
      ctx.lineWidth = Math.max(1.2, s * 0.55);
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

  const drawFrame = (t, dt) => {
    if (canvasDirty) syncCanvas();
    const stepDt = RM ? 0 : clamp(dt, 0, 0.05);
    if (RM) {
      mix = 1;
    } else {
      elapsed += stepDt;
      mix = lerpRate(mix, computeTargetMix(elapsed), 10.0, stepDt);
    }
    const merged = RM || mix > 0.5;
    if (merged !== lastMerged) {
      lastMerged = merged;
      sec.classList.toggle("is-merged", merged);
    }

    if (!RM) yaw += stepDt * (0.08 + 0.22 * mix);

    const mxNorm = !RM && finePointer && mouse.seen ? mouse.x / Math.max(window.innerWidth, 1) - 0.5 : 0;
    const myNorm = !RM && finePointer && mouse.seen ? mouse.y / Math.max(window.innerHeight, 1) - 0.5 : 0;
    const yw = RM ? 0.42 : lerp(Math.sin(t * 0.4) * 0.12, yaw + mxNorm * 0.55, mix);
    const pt = RM ? -0.28 : lerp(-0.12, -0.3 + myNorm * 0.28, mix);
    const cyw = Math.cos(yw);
    const syw = Math.sin(yw);
    const cp = Math.cos(pt);
    const sp = Math.sin(pt);

    const projInto = (vx, vy, vz, out) => {
      const X = vx * cyw - vz * syw;
      let Z = vx * syw + vz * cyw;
      const Y = vy * cp - Z * sp;
      Z = vy * sp + Z * cp;
      const f = 4 / (4 + Z);
      out.x = CX + X * R * f;
      out.y = CY + Y * R * f;
      out.Z = Z;
      out.f = f;
    };

    ctx.clearRect(0, 0, W, H);
    ctx.strokeStyle = `rgba(255, 255, 255, ${0.06 + 0.05 * mix})`;
    ctx.lineWidth = 1.2;
    for (let i = 0; i < AXES.length; i++) {
      const ax = AXES[i];
      projInto(ax[0], ax[1], ax[2], tmpA);
      projInto(ax[3], ax[4], ax[5], tmpB);
      ctx.beginPath();
      ctx.moveTo(tmpA.x, tmpA.y);
      ctx.lineTo(tmpB.x, tmpB.y);
      ctx.stroke();
    }

    for (let i = 0; i < P.length; i++) {
      const o = P[i];
      const q = o.q;
      const k = easeIO(clamp(mix * 1.35 - q.d * 0.35, 0, 1));
      projInto(
        lerp(q.sep0, q.mer0, k),
        lerp(q.sep1, q.mer1, k),
        lerp(q.sep2, q.mer2, k),
        o,
      );
    }
    for (let i = 0; i < C.length; i++) {
      const c = cents[i];
      projInto(c[0], c[1], c[2], C[i]);
    }

    if (mix > 0.3) {
      ctx.lineWidth = 1.1;
      ctx.strokeStyle = `rgba(255, 255, 255, ${(mix - 0.3) * 0.16})`;
      ctx.beginPath();
      for (let i = 0; i < P.length; i++) {
        const o = P[i];
        const c = C[o.q.c];
        ctx.moveTo(o.x, o.y);
        ctx.lineTo(c.x, c.y);
      }
      ctx.stroke();
    }

    if (!RM && mix > 0.68) {
      query.t += stepDt;
      if (query.t > 2.6) {
        query.t = 0;
        query.c = (query.c + 1 + Math.floor(Math.random() * 4)) % CONCEPTS.length;
      }
      const a = Math.sin(clamp(query.t / 2.6, 0, 1) * Math.PI);
      groupBuf.length = 0;
      let src = null;
      for (let i = 0; i < P.length; i++) {
        const o = P[i];
        if (o.q.c === query.c) {
          groupBuf.push(o);
          if (!src && o.q.m === 0) src = o;
        }
      }
      if (src) {
        ctx.lineWidth = 1.8;
        ctx.strokeStyle = `rgba(255, 255, 255, ${a * 0.55})`;
        ctx.beginPath();
        for (let i = 0; i < groupBuf.length; i++) {
          const o = groupBuf[i];
          if (o === src) continue;
          ctx.moveTo(src.x, src.y);
          ctx.lineTo(o.x, o.y);
        }
        ctx.stroke();
        ctx.beginPath();
        ctx.arc(src.x, src.y, (10 + a * 6) * S, 0, Math.PI * 2);
        ctx.strokeStyle = `rgba(138, 180, 248, ${a * 0.8})`;
        ctx.stroke();
      }
    }

    P.sort(sortByZ);
    for (let i = 0; i < P.length; i++) {
      const o = P[i];
      const col = MOD[o.q.m].c;
      ctx.fillStyle = col;
      ctx.strokeStyle = col;
      ctx.globalAlpha = clamp(0.45 + (1 - o.Z) * 0.4, 0.25, 1);
      drawGlyph(o.q.m, o.x, o.y, 4.2 * S * o.f);
    }
    ctx.globalAlpha = 1;

    if (pillWidthsDirty) measurePills();
    ctx.font = FONT_STR;
    ctx.textAlign = "center";
    if (mix < 0.6) {
      ctx.fillStyle = `rgba(255, 255, 255, ${(1 - mix / 0.6) * 0.72})`;
      for (let i = 0; i < MOD.length; i++) {
        projInto((i - 1.5) * SEP, 0.72, 0, tmpA);
        ctx.fillText(MOD[i].n, tmpA.x, tmpA.y + 18 * S);
      }
    }

    if (mix > 0.52) {
      const a = (mix - 0.52) / 0.48;
      const minX = Math.min(W - 190, Math.max(W * 0.43, copyRight + 24));
      const maxX = Math.max(minX + 80, W - 28);
      const minY = 96;
      const maxY = H - 108;
      const pillH = Math.round(22 * S);
      const minGapY = Math.round(26 * S);

      for (let i = 0; i < pills.length; i++) {
        const pill = pills[i];
        const c = C[i];
        const halfW = pill.w / 2;
        pill.x = clamp(c.x, minX + halfW, Math.max(minX + halfW, maxX - halfW));
        pill.y = clamp(c.y - 42 * S * c.f, minY + pillH / 2, maxY - pillH / 2);
        pill.z = c.Z;
        byY[i] = pill;
      }

      byY.sort(sortByY);
      for (let pass = 0; pass < 3; pass++) {
        for (let i = 1; i < byY.length; i++) {
          const bot = byY[i];
          for (let j = i - 1; j >= 0; j--) {
            const top = byY[j];
            if (Math.abs(bot.x - top.x) >= (bot.w + top.w) / 2 + 8) continue;
            if (bot.y - top.y < minGapY) bot.y = top.y + minGapY;
          }
        }
        for (let i = byY.length - 1; i >= 0; i--) {
          const bot = byY[i];
          bot.y = clamp(bot.y, minY + pillH / 2, maxY - pillH / 2);
          for (let j = i - 1; j >= 0; j--) {
            const top = byY[j];
            if (Math.abs(bot.x - top.x) >= (bot.w + top.w) / 2 + 8) continue;
            if (bot.y - top.y < minGapY) top.y = Math.max(minY + pillH / 2, bot.y - minGapY);
          }
        }
      }

      byY.sort(sortPillZ);
      for (let i = 0; i < byY.length; i++) {
        const pill = byY[i];
        ctx.fillStyle = `rgba(6, 7, 10, ${a * 0.78})`;
        roundRectPath(ctx, pill.x - pill.w / 2, pill.y - pillH / 2, pill.w, pillH, pillH / 2);
        ctx.fill();
        ctx.fillStyle = `rgba(255, 255, 255, ${a * 0.92})`;
        ctx.fillText(pill.name, pill.x, pill.y + 4.5 * S);
      }
    }
  };

  let rafId = 0;
  let lastTime = 0;
  let running = false;

  const isPaused = () => document.hidden || document.body.classList.contains("is-paused");

  const tick = (now) => {
    if (!running || isPaused()) {
      running = false;
      rafId = 0;
      return;
    }
    const dt = Math.min(48, Math.max(0, now - lastTime)) / 1000;
    lastTime = now;
    drawFrame(now / 1000, dt);
    rafId = requestAnimationFrame(tick);
  };

  const startLoop = (reset) => {
    if (RM) {
      drawFrame(0, 0);
      return;
    }
    if (reset) {
      elapsed = 0;
      mix = 0;
      yaw = 0;
      query.c = 0;
      query.t = 0;
      lastMerged = false;
      sec.classList.remove("is-merged");
    }
    if (running || isPaused()) return;
    running = true;
    lastTime = performance.now();
    rafId = requestAnimationFrame(tick);
  };

  const stopLoop = () => {
    running = false;
    if (rafId) {
      cancelAnimationFrame(rafId);
      rafId = 0;
    }
  };

  const syncActiveState = (resetOnEnter) => {
    if (isRender || !document.body.classList.contains("present")) {
      stopLoop();
      drawFrame(0, 0);
      return;
    }
    if (sec.classList.contains("active") && !isPaused()) startLoop(resetOnEnter);
    else stopLoop();
  };

  syncCanvas();
  drawFrame(0, 0);

  if (document.fonts && document.fonts.ready) {
    document.fonts.ready.then(() => {
      updateCopyRight();
      pillWidthsDirty = true;
      if (isRender || sec.classList.contains("active")) drawFrame(RM ? 0 : performance.now() / 1000, 0);
      else canvasDirty = true;
    });
  }

  window.addEventListener("resize", () => {
    canvasDirty = true;
    if (isRender || sec.classList.contains("active")) {
      syncCanvas();
      drawFrame(RM ? 0 : performance.now() / 1000, 0);
    }
  }, { passive: true });

  const onReduceChange = (e) => {
    RM = isRender || e.matches;
    if (RM) {
      stopLoop();
      drawFrame(0, 0);
    } else {
      syncActiveState(false);
    }
  };
  if (mqReduce) {
    if (typeof mqReduce.addEventListener === "function") mqReduce.addEventListener("change", onReduceChange);
    else if (typeof mqReduce.addListener === "function") mqReduce.addListener(onReduceChange);
  }

  document.addEventListener("visibilitychange", () => {
    if (document.hidden) stopLoop();
    else syncActiveState(false);
  });

  let wasActive = sec.classList.contains("active");
  new MutationObserver(() => {
    const nowActive = sec.classList.contains("active");
    if (nowActive !== wasActive) {
      wasActive = nowActive;
      syncActiveState(nowActive);
    }
  }).observe(sec, { attributes: true, attributeFilter: ["class"] });

  new MutationObserver(() => {
    if (isPaused()) stopLoop();
    else syncActiveState(false);
  }).observe(document.body, { attributes: true, attributeFilter: ["class"] });

  syncActiveState(true);
})();
