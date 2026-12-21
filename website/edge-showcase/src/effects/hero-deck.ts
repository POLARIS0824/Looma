import { $, $$, clamp, hasFinePointer, LifecycleRegistry, prefersReducedMotion } from '../core/runtime';
import { listenWithReg, watchReducedMotion } from './motion';

export function initHeroSlides(reg: LifecycleRegistry): void {
  const slides = $$<HTMLElement>('[data-hero-slide]');
  const dots = $$<HTMLButtonElement>('[data-hero-dot]');
  const card = $<HTMLElement>('#heroCard');
  if (!slides.length) return;

  let active = 0;
  let timer = 0;
  let paused = false;
  let disposed = false;
  let reduced = prefersReducedMotion();

  const applySlide = (nextIdx: number) => {
    const idx = ((nextIdx % slides.length) + slides.length) % slides.length;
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
  };

  const scheduleNext = () => {
    window.clearTimeout(timer);
    if (disposed || paused || reduced || slides.length <= 1) return;
    timer = window.setTimeout(() => {
      applySlide(active + 1);
      scheduleNext();
    }, 4600);
  };

  dots.forEach((dot, i) => {
    listenWithReg(reg, dot, 'click', () => {
      applySlide(i);
      scheduleNext();
    });
    listenWithReg(reg, dot, 'keydown', (e) => {
      if (!(e instanceof KeyboardEvent)) return;
      if (e.key === 'ArrowRight' || e.key === 'ArrowLeft') {
        e.preventDefault();
        const dir = e.key === 'ArrowRight' ? 1 : -1;
        const target = (i + dir + dots.length) % dots.length;
        applySlide(target);
        dots[target]?.focus();
        scheduleNext();
      }
    });
  });

  if (card) {
    listenWithReg(reg, card, 'pointerenter', () => {
      paused = true;
      window.clearTimeout(timer);
    });
    listenWithReg(reg, card, 'pointerleave', () => {
      paused = false;
      scheduleNext();
    });
  }

  reduced = watchReducedMotion(reg, (next) => {
    reduced = next;
    if (reduced) {
      window.clearTimeout(timer);
    } else {
      scheduleNext();
    }
  });

  applySlide(0);
  scheduleNext();

  reg.onCleanup(() => {
    disposed = true;
    window.clearTimeout(timer);
  });
}

export function initHeroParallax(reg: LifecycleRegistry): void {
  const card = $<HTMLElement>('#heroCard');
  const deck = $<HTMLElement>('#heroDeck');
  if (!card || !deck || !hasFinePointer() || prefersReducedMotion()) return;

  let reduced = watchReducedMotion(reg, (next) => {
    reduced = next;
    if (reduced) {
      deck.style.setProperty('--px', '0');
      deck.style.setProperty('--py', '0');
    }
  });

  reg.listen(
    card,
    'pointermove',
    (e) => {
      if (reduced || !(e instanceof PointerEvent)) return;
      const r = card.getBoundingClientRect();
      if (!r.width || !r.height) return;
      const nx = clamp((e.clientX - r.left) / r.width - 0.5, -0.5, 0.5) * 2;
      const ny = clamp((e.clientY - r.top) / r.height - 0.5, -0.5, 0.5) * 2;
      deck.style.setProperty('--px', nx.toFixed(3));
      deck.style.setProperty('--py', ny.toFixed(3));
    },
    { passive: true },
  );

  reg.listen(card, 'pointerleave', () => {
    deck.style.setProperty('--px', '0');
    deck.style.setProperty('--py', '0');
  });

  reg.onCleanup(() => {
    deck.style.removeProperty('--px');
    deck.style.removeProperty('--py');
  });
}
