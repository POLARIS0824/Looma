import { $, $$, clamp, LifecycleRegistry } from '../core/runtime';
import { Lang, SHOWCASE_COPY } from '../data/content';
import { bindResizeAndLoad, listenWithReg } from './motion';

export function initShowcaseCarousel(lang: Lang, reg: LifecycleRegistry): (index: number) => void {
  const viewport = $<HTMLElement>('#showcaseViewport');
  const track = $<HTMLElement>('#showcaseTrack');
  const slides = $$<HTMLElement>('.stage-slide', track ?? document);
  const dots = $$<HTMLButtonElement>('[data-showcase-dot]');
  const prevBtn = $<HTMLButtonElement>('#showcasePrev');
  const nextBtn = $<HTMLButtonElement>('#showcaseNext');
  const titleEl = $<HTMLElement>('#showcaseTitle');
  const descEl = $<HTMLElement>('#showcaseDesc');

  if (!viewport || !track || !slides.length) {
    return () => undefined;
  }

  let active = 0;

  const updateOffset = () => {
    const vpWidth = viewport.clientWidth || window.innerWidth;
    const slide = slides[active];
    if (!slide) return;
    const slideWidth = slide.offsetWidth || Math.min(vpWidth * 0.84, 1080);
    const slideLeft = slide.offsetLeft;
    const tx = (vpWidth - slideWidth) / 2 - slideLeft;
    track.style.transform = `translate3d(${tx.toFixed(1)}px, 0, 0)`;
  };

  const goTo = (nextIdx: number) => {
    const idx = clamp(nextIdx, 0, slides.length - 1);
    active = idx;

    slides.forEach((s, i) => {
      const on = i === idx;
      s.classList.toggle('is-active', on);
      s.setAttribute('aria-hidden', String(!on));
    });
    dots.forEach((d, i) => {
      const on = i === idx;
      d.classList.toggle('is-active', on);
      d.setAttribute('aria-selected', String(on));
    });

    if (prevBtn) prevBtn.disabled = idx === 0;
    if (nextBtn) nextBtn.disabled = idx === slides.length - 1;

    const meta = SHOWCASE_COPY.slides[idx];
    if (meta && titleEl) titleEl.textContent = meta.title[lang];
    if (meta && descEl) descEl.textContent = meta.desc[lang];

    // Pause video automatically when sliding away from the walkthrough slide.
    if (meta?.kind !== 'video') {
      const vid = $<HTMLVideoElement>('#gVideo video');
      if (vid && !vid.paused) vid.pause();
    }

    updateOffset();
  };

  dots.forEach((d, i) => {
    listenWithReg(reg, d, 'click', () => goTo(i));
    listenWithReg(reg, d, 'keydown', (e) => {
      if (!(e instanceof KeyboardEvent)) return;
      if (e.key === 'ArrowRight') {
        e.preventDefault();
        goTo(i + 1);
        dots[active]?.focus();
      } else if (e.key === 'ArrowLeft') {
        e.preventDefault();
        goTo(i - 1);
        dots[active]?.focus();
      }
    });
  });

  slides.forEach((s, i) => {
    listenWithReg(reg, s, 'click', (e) => {
      if (i !== active) {
        e.preventDefault();
        goTo(i);
      }
    });
  });

  if (prevBtn) listenWithReg(reg, prevBtn, 'click', () => goTo(active - 1));
  if (nextBtn) listenWithReg(reg, nextBtn, 'click', () => goTo(active + 1));

  // Pointer swipe support on the stage track
  let dragging = false;
  let startX = 0;
  let deltaX = 0;
  listenWithReg(reg, viewport, 'pointerdown', (e) => {
    if (!(e instanceof PointerEvent)) return;
    const t = e.target as Element | null;
    if (t?.closest('button, a, video, .seg')) return;
    dragging = true;
    startX = e.clientX;
    deltaX = 0;
  });
  listenWithReg(reg, window, 'pointermove', (e) => {
    if (!dragging || !(e instanceof PointerEvent)) return;
    deltaX = e.clientX - startX;
  });
  listenWithReg(reg, window, 'pointerup', () => {
    if (!dragging) return;
    dragging = false;
    if (Math.abs(deltaX) > 56) {
      goTo(deltaX < 0 ? active + 1 : active - 1);
    }
    deltaX = 0;
  });

  // Wire asymmetric Explore card links that jump to a specific slide
  $$<HTMLAnchorElement>('[data-jump-slide]').forEach((link) => {
    listenWithReg(reg, link, 'click', () => {
      const idx = Number(link.dataset.jumpSlide);
      if (Number.isFinite(idx)) {
        goTo(idx);
      }
    });
  });

  bindResizeAndLoad(reg, viewport, updateOffset);
  goTo(0);

  reg.onCleanup(() => {
    track.style.transform = '';
  });

  return goTo;
}
