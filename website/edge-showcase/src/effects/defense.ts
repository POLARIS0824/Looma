import { $, $$, escapeHtml, LifecycleRegistry } from '../core/runtime';
import { AGENT_COPY, EVOLUTION_COPY, Lang, SYNC_SIM_COPY } from '../data/content';

export function initAgentTrace(lang: Lang, reg: LifecycleRegistry): void {
  const stepEls = $$<HTMLElement>('.trace-step');
  const outBox = $<HTMLElement>('#traceOutputBody');
  const playBtn = $<HTMLButtonElement>('#tracePlayBtn');
  const nextBtn = $<HTMLButtonElement>('#traceNextBtn');
  const allBtn = $<HTMLButtonElement>('#traceAllBtn');
  const resetBtn = $<HTMLButtonElement>('#traceResetBtn');
  if (!stepEls.length || !outBox) return;

  const total = AGENT_COPY.traceSteps.length;
  let active = 0; // 0 = initial awaiting, 1..total = step index reached
  let timer = 0;
  let playing = false;

  const stopTimer = () => {
    playing = false;
    if (timer) {
      window.clearInterval(timer);
      timer = 0;
    }
    if (playBtn) playBtn.textContent = AGENT_COPY.traceControls.play[lang];
  };

  const renderState = () => {
    stepEls.forEach((el, i) => {
      const idx = i + 1;
      el.classList.toggle('is-done', active > idx || active === total);
      el.classList.toggle('is-current', active === idx && active < total);
    });

    if (active === 0) {
      outBox.innerHTML = `<p class="trace-output__status">${escapeHtml(AGENT_COPY.traceOutputWaiting[lang])}</p>`;
      return;
    }

    if (active < 3) {
      const st = AGENT_COPY.traceSteps[active - 1];
      outBox.innerHTML = `<p class="trace-output__status"><strong>${escapeHtml(st.tool)}</strong> — ${escapeHtml(st.detail[lang])}</p>`;
      return;
    }

    if (active < total) {
      outBox.innerHTML = `
        <div class="trace-token">LOOMA-DEFENSE-050</div>
        <p class="trace-output__status" style="margin-top:10px">${escapeHtml(AGENT_COPY.traceSteps[active - 1].detail[lang])}</p>`;
      return;
    }

    outBox.innerHTML = `
      <div class="trace-token">LOOMA-DEFENSE-050</div>
      <ul>
        ${AGENT_COPY.traceOutputItems
          .map(
            (item) =>
              `<li><b>${escapeHtml(item.label[lang])}</b>: ${escapeHtml(item.text[lang])} <em>(${escapeHtml(item.cite)})</em></li>`,
          )
          .join('')}
      </ul>`;
  };

  const startPlay = () => {
    if (playing) {
      stopTimer();
      return;
    }
    if (active >= total) active = 0;
    playing = true;
    if (playBtn) playBtn.textContent = AGENT_COPY.traceControls.pause[lang];
    active = Math.max(1, active);
    renderState();
    timer = window.setInterval(() => {
      if (active >= total) {
        stopTimer();
        return;
      }
      active++;
      renderState();
    }, 1050);
  };

  playBtn?.addEventListener('click', startPlay);
  nextBtn?.addEventListener('click', () => {
    stopTimer();
    active = active >= total ? total : active + 1;
    renderState();
  });
  allBtn?.addEventListener('click', () => {
    stopTimer();
    active = total;
    renderState();
  });
  resetBtn?.addEventListener('click', () => {
    stopTimer();
    active = 0;
    renderState();
  });
  stepEls.forEach((el, i) => {
    el.addEventListener('click', () => {
      stopTimer();
      active = i + 1;
      renderState();
    });
  });

  // Start with full summary visible so defense slides read cleanly on first glance
  active = total;
  renderState();
  reg.onCleanup(stopTimer);
}

export function initSyncSimulator(lang: Lang): void {
  const tabs = $$<HTMLButtonElement>('.sync-tab');
  const grid = $<HTMLElement>('#syncSimGrid');
  const note = $<HTMLElement>('#syncSimNote');
  if (!tabs.length || !grid || !note) return;

  const renderScenario = (id: string) => {
    const sc = SYNC_SIM_COPY.scenarios.find((s) => s.id === id) ?? SYNC_SIM_COPY.scenarios[0];
    tabs.forEach((b) => b.classList.toggle('is-active', b.dataset.sync === sc.id));

    const cols = [
      { key: lang === 'zh' ? '本地状态' : 'Local', data: sc.local, cls: '' },
      { key: lang === 'zh' ? '同步基线' : 'Baseline', data: sc.baseline, cls: '' },
      { key: lang === 'zh' ? '远端对象' : 'Remote (R2/S3)', data: sc.remote, cls: '' },
      { key: lang === 'zh' ? 'SyncPlanner 决策' : 'Planned Action', data: sc.action, cls: 'sync-node--action' },
    ];

    grid.innerHTML = cols
      .map(
        (c) => `
        <div class="sync-node ${c.cls}">
          <small>${escapeHtml(c.key)}</small>
          <strong>${escapeHtml(c.data.title[lang])}</strong>
          <p>${escapeHtml(c.data.desc[lang])}</p>
          <code>${escapeHtml(c.data.meta)}</code>
        </div>`,
      )
      .join('');
    note.textContent = sc.footnote[lang];
  };

  tabs.forEach((btn) => {
    btn.addEventListener('click', () => {
      if (btn.dataset.sync) renderScenario(btn.dataset.sync);
    });
  });
  renderScenario(SYNC_SIM_COPY.scenarios[0].id);
}

export function initArchInspector(lang: Lang): void {
  const layerBtns = $$<HTMLButtonElement>('.arch-layer');
  const detail = $<HTMLElement>('#archDetail');
  if (!layerBtns.length || !detail) return;

  const selectLayer = (id: string) => {
    const spec = EVOLUTION_COPY.archLayers.find((l) => l.id === id) ?? EVOLUTION_COPY.archLayers[1];
    layerBtns.forEach((btn) => {
      const bid = btn.dataset.layer ?? '';
      btn.classList.toggle('is-active', bid === spec.id);
      btn.classList.toggle('is-allowed', spec.allowedTargets.includes(bid as typeof spec.id));
    });

    detail.innerHTML = `
      <h4>${escapeHtml(spec.label)}</h4>
      <p>${escapeHtml(spec.summary[lang])}</p>
      <ul class="arch-rule-list">
        ${spec.rules
          .map(
            (r) =>
              `<li class="${r.kind === 'block' ? 'is-block' : r.kind === 'allow' ? 'is-allow' : ''}">${escapeHtml(r.text[lang])}</li>`,
          )
          .join('')}
      </ul>`;
  };

  layerBtns.forEach((btn) => {
    btn.addEventListener('click', () => {
      if (btn.dataset.layer) selectLayer(btn.dataset.layer);
    });
  });
  selectLayer('feature');
}

export function initChapterRail(reg: LifecycleRegistry): void {
  const dots = $$<HTMLAnchorElement>('.chapter-rail a');
  const secs = dots
    .map((a) => document.getElementById(a.dataset.rail ?? ''))
    .filter((el): el is HTMLElement => Boolean(el));
  if (!dots.length || !secs.length) return;

  let rafPending = false;
  const update = () => {
    rafPending = false;
    const mid = window.innerHeight * 0.45;
    let current = secs[0]?.id ?? 'top';
    for (const sec of secs) {
      const r = sec.getBoundingClientRect();
      if (r.top <= mid && r.bottom > mid) {
        current = sec.id;
        break;
      }
    }
    dots.forEach((a) => a.classList.toggle('is-active', a.dataset.rail === current));
  };

  reg.listen(
    window,
    'scroll',
    () => {
      if (!rafPending) {
        rafPending = true;
        requestAnimationFrame(update);
      }
    },
    { passive: true },
  );
  update();
}
