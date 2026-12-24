import { $, $$, LifecycleRegistry, prefersReducedMotion } from '../core/runtime';
import {
  AGENT_STAGE,
  ARCH_STAGE,
  HIGHLIGHTS_COPY,
  Lang,
  SHOT_GROUPS,
  SYNC_STAGE,
} from '../data/content';

export function initArchStage(lang: Lang, reg: LifecycleRegistry): void {
  const btns = $$<HTMLButtonElement>('[data-arch-node]');
  const leavesEl = $<HTMLElement>('#archLeaves');
  const gateEl = $<HTMLElement>('#archGateNote');
  const paths = $$<SVGPathElement>('[data-arch-path]');
  if (!btns.length || !leavesEl || !gateEl) return;

  const select = (id: string) => {
    const node = ARCH_STAGE.nodes.find((n) => n.id === id) ?? ARCH_STAGE.nodes[1];
    btns.forEach((b) => {
      const on = b.dataset.archNode === node.id;
      b.classList.toggle('is-active', on);
      b.setAttribute('aria-pressed', String(on));
    });
    paths.forEach((p) => {
      p.classList.toggle('is-active', p.dataset.archPath === node.id);
    });
    leavesEl.innerHTML = node.leaves
      .map((item) => `<span class="mind-leaf">${item}</span>`)
      .join('');
    gateEl.textContent = node.gateNote[lang];
  };

  btns.forEach((b) => {
    reg.listen(b, 'click', () => {
      if (b.dataset.archNode) select(b.dataset.archNode);
    });
  });

  select('feature');
}

export function initAgentStage(lang: Lang, reg: LifecycleRegistry): void {
  const stepEls = $$<HTMLElement>('[data-agent-step]');
  const playBtn = $<HTMLButtonElement>('#agentPlayBtn');
  const resetBtn = $<HTMLButtonElement>('#agentResetBtn');
  const modeBtns = $$<HTMLButtonElement>('[data-agent-mode]');
  const modeDescEl = $<HTMLElement>('#agentModeDesc');
  if (!stepEls.length) return;

  let activeIdx = 0;
  let timer = 0;
  let playing = !prefersReducedMotion();

  const renderStep = (idx: number) => {
    activeIdx = idx;
    stepEls.forEach((el, i) => {
      el.classList.toggle('is-active', i === activeIdx);
      el.classList.toggle('is-done', i < activeIdx);
    });
  };

  const syncPlayBtn = () => {
    if (!playBtn) return;
    playBtn.setAttribute('aria-pressed', String(playing));
    playBtn.textContent = playing ? (lang === 'zh' ? '暂停' : 'Pause') : lang === 'zh' ? '回放' : 'Play';
  };

  const stop = () => {
    playing = false;
    if (timer) {
      window.clearInterval(timer);
      timer = 0;
    }
    syncPlayBtn();
  };

  const start = () => {
    if (timer) window.clearInterval(timer);
    playing = true;
    syncPlayBtn();
    timer = window.setInterval(() => {
      renderStep((activeIdx + 1) % AGENT_STAGE.steps.length);
    }, 1800);
  };

  stepEls.forEach((el, i) => {
    reg.listen(el, 'click', () => {
      stop();
      renderStep(i);
    });
  });

  if (playBtn) {
    reg.listen(playBtn, 'click', () => {
      if (playing) stop();
      else start();
    });
  }

  if (resetBtn) {
    reg.listen(resetBtn, 'click', () => {
      stop();
      renderStep(0);
    });
  }

  modeBtns.forEach((btn) => {
    reg.listen(btn, 'click', () => {
      const m = btn.dataset.agentMode === 'cloud' ? 'cloud' : 'local';
      modeBtns.forEach((b) => {
        const on = b.dataset.agentMode === m;
        b.classList.toggle('is-active', on);
        b.setAttribute('aria-pressed', String(on));
      });
      if (modeDescEl) modeDescEl.textContent = AGENT_STAGE.modeDesc[m][lang];
    });
  });

  renderStep(0);
  if (playing) start();
  else syncPlayBtn();

  reg.onCleanup(stop);
}

export function initSyncStage(lang: Lang, reg: LifecycleRegistry): void {
  const stage = $<HTMLElement>('#syncStage');
  const tabs = $$<HTMLButtonElement>('[data-sync-tab]');
  const localEl = $<HTMLElement>('#syncLocalLbl');
  const plannerEl = $<HTMLElement>('#syncPlannerLbl');
  const remoteEl = $<HTMLElement>('#syncRemoteLbl');
  const summaryEl = $<HTMLElement>('#syncSummary');
  if (!stage || !tabs.length) return;

  const select = (id: string) => {
    const sc = SYNC_STAGE.scenarios.find((s) => s.id === id) ?? SYNC_STAGE.scenarios[0];
    stage.dataset.mode = sc.id;
    tabs.forEach((b) => {
      const on = b.dataset.syncTab === sc.id;
      b.classList.toggle('is-active', on);
      b.setAttribute('aria-selected', String(on));
    });
    if (localEl) localEl.textContent = sc.localLabel[lang];
    if (plannerEl) plannerEl.textContent = sc.plannerLabel[lang];
    if (remoteEl) remoteEl.textContent = sc.remoteLabel[lang];
    if (summaryEl) summaryEl.textContent = sc.summary[lang];
  };

  tabs.forEach((b) => {
    reg.listen(b, 'click', () => {
      if (b.dataset.syncTab) select(b.dataset.syncTab);
    });
  });

  select('first');
}

export function initShotGroupSwitcher(lang: Lang, reg: LifecycleRegistry): void {
  const tabs = $$<HTMLButtonElement>('[data-shot-group]');
  const host = $<HTMLElement>('#shotsTrioHost');
  if (!tabs.length || !host) return;

  const renderGroup = (id: string) => {
    const grp = SHOT_GROUPS.find((g) => g.id === id) ?? SHOT_GROUPS[0];
    tabs.forEach((b) => {
      const on = b.dataset.shotGroup === grp.id;
      b.classList.toggle('is-active', on);
      b.setAttribute('aria-selected', String(on));
    });
    host.innerHTML = grp.shots
      .map(
        (s) => `
      <figure class="stage-shot">
        <button class="stage-shot__frame stage-shot__btn" type="button" data-zoom-src="${s.src}" data-zoom-cap="${s.label[lang]}" aria-label="${s.label[lang]}">
          <img src="${s.src}" alt="${s.alt[lang]}" width="540" height="1188" decoding="async" draggable="false" />
        </button>
        <figcaption>${s.label[lang]}</figcaption>
      </figure>`,
      )
      .join('');
  };

  tabs.forEach((b) => {
    reg.listen(b, 'click', () => {
      if (b.dataset.shotGroup) renderGroup(b.dataset.shotGroup);
    });
  });

  renderGroup(SHOT_GROUPS[0].id);
}

export function initHighlightsCarousel(lang: Lang, reg: LifecycleRegistry): void {
  const quoteEl = $<HTMLElement>('#hlQuote');
  const linkEl = $<HTMLAnchorElement>('#hlSource');
  const dots = $$<HTMLButtonElement>('[data-hl-dot]');
  const wrap = $<HTMLElement>('#highlights');
  if (!quoteEl || !linkEl || !dots.length) return;

  let active = 0;
  let timer = 0;
  const reduced = prefersReducedMotion();

  const apply = (idx: number) => {
    active = ((idx % HIGHLIGHTS_COPY.length) + HIGHLIGHTS_COPY.length) % HIGHLIGHTS_COPY.length;
    const item = HIGHLIGHTS_COPY[active];
    quoteEl.textContent = item.quote[lang];
    linkEl.textContent = item.source[lang];
    linkEl.href = item.href;
    dots.forEach((d, i) => {
      const on = i === active;
      d.classList.toggle('is-active', on);
      d.setAttribute('aria-selected', String(on));
    });
  };

  const schedule = () => {
    window.clearTimeout(timer);
    if (reduced) return;
    timer = window.setTimeout(() => {
      apply(active + 1);
      schedule();
    }, 5200);
  };

  dots.forEach((d, i) => {
    reg.listen(d, 'click', () => {
      apply(i);
      schedule();
    });
  });

  if (wrap) {
    reg.listen(wrap, 'pointerenter', () => window.clearTimeout(timer));
    reg.listen(wrap, 'pointerleave', schedule);
  }

  apply(0);
  schedule();
  reg.onCleanup(() => window.clearTimeout(timer));
}

export function initLightbox(reg: LifecycleRegistry): void {
  const modal = $<HTMLElement>('#mediaLightbox');
  const imgEl = $<HTMLImageElement>('#lightboxImg');
  const capEl = $<HTMLElement>('#lightboxCaption');
  const closeBtn = $<HTMLButtonElement>('#lightboxClose');
  if (!modal || !imgEl || !capEl || !closeBtn) return;

  let lastFocus: HTMLElement | null = null;

  const close = () => {
    if (!modal.classList.contains('is-open')) return;
    modal.classList.remove('is-open');
    modal.setAttribute('aria-hidden', 'true');
    imgEl.removeAttribute('src');
    lastFocus?.focus?.();
    lastFocus = null;
  };

  // Delegate clicks so dynamically switched screenshot trios also zoom cleanly.
  reg.listen(document, 'click', (e) => {
    const target = e.target instanceof Element ? e.target.closest<HTMLElement>('[data-zoom-src]') : null;
    if (!target) return;
    const src = target.dataset.zoomSrc;
    if (!src) return;
    e.preventDefault();
    lastFocus = target;
    imgEl.src = src;
    imgEl.alt = target.dataset.zoomCap ?? '';
    capEl.textContent = target.dataset.zoomCap ?? '';
    modal.classList.add('is-open');
    modal.setAttribute('aria-hidden', 'false');
    closeBtn.focus?.();
  });

  reg.listen(closeBtn, 'click', close);
  reg.listen(modal, 'click', (e) => {
    if (e.target === modal) close();
  });
  reg.listen(document, 'keydown', (e) => {
    if (e instanceof KeyboardEvent && e.key === 'Escape') close();
  });
}
