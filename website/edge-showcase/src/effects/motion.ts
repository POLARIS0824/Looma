import {
  clamp,
  devicePixelRatioClamped,
  lerp,
  LifecycleRegistry,
  prefersReducedMotion,
} from '../core/runtime';

/** Frame-rate independent exponential smoothing toward `target`. */
export function lerpRate(cur: number, target: number, rate: number, dt: number): number {
  const clampedDt = clamp(dt, 0, 0.05);
  if (clampedDt <= 0) return cur;
  return lerp(cur, target, 1 - Math.exp(-rate * clampedDt));
}

/** Subscribes a resize handler to `reg.observeResize` (when available) alongside window resize & app load. */
export function bindResizeAndLoad(
  reg: LifecycleRegistry,
  hostEl: Element | null | undefined,
  resize: () => void,
): void {
  reg.listen(window, 'resize', resize);
  reg.listen(document, 'app:loaded', resize);
  if (!hostEl) return;

  const maybeObserve: unknown = Reflect.get(reg, 'observeResize');
  if (typeof maybeObserve === 'function') {
    Reflect.apply(maybeObserve, reg, [hostEl, resize]);
    return;
  }

  if (typeof ResizeObserver !== 'undefined') {
    const ro = new ResizeObserver(resize);
    ro.observe(hostEl);
    reg.onCleanup(() => ro.disconnect());
  }
}

/** Recomputes canvas backing resolution from current DPR and calibrates context transform for fractional DPRs. */
export function syncCanvasViewport(
  cv: HTMLCanvasElement,
  ctx: CanvasRenderingContext2D,
  width: number,
  height: number,
): { w: number; h: number } {
  const w = Math.max(1, width);
  const h = Math.max(1, height);
  const dpr = devicePixelRatioClamped();
  cv.width = Math.max(1, Math.round(w * dpr));
  cv.height = Math.max(1, Math.round(h * dpr));
  ctx.setTransform(cv.width / w, 0, 0, cv.height / h, 0, 0);
  return { w, h };
}

/** Returns initial reduced-motion state and subscribes to live media query changes via `reg`. */
export function watchReducedMotion(
  reg: LifecycleRegistry,
  onChange: (reduced: boolean) => void,
): boolean {
  const initial = prefersReducedMotion();
  if (typeof window !== 'undefined' && typeof window.matchMedia === 'function') {
    const mq = window.matchMedia('(prefers-reduced-motion: reduce)');
    if (typeof mq.addEventListener === 'function') {
      reg.listen(mq, 'change', () => onChange(mq.matches));
    }
  }
  return initial;
}

/** Attaches an event listener via `reg.listen` when a registry is provided, or directly otherwise. */
export function listenWithReg<K extends keyof WindowEventMap>(
  reg: LifecycleRegistry | undefined,
  target: Window,
  type: K,
  listener: (ev: WindowEventMap[K]) => void,
  options?: AddEventListenerOptions | boolean,
): void;
export function listenWithReg(
  reg: LifecycleRegistry | undefined,
  target: EventTarget,
  type: string,
  listener: EventListenerOrEventListenerObject,
  options?: AddEventListenerOptions | boolean,
): void;
export function listenWithReg(
  reg: LifecycleRegistry | undefined,
  target: EventTarget,
  type: string,
  listener: EventListenerOrEventListenerObject,
  options?: AddEventListenerOptions | boolean,
): void {
  if (reg) {
    reg.listen(target, type, listener, options);
  } else {
    target.addEventListener(type, listener, options);
  }
}

export interface PointerReading {
  clientX: number;
  clientY: number;
  pointerId: number;
  isTouch: boolean;
}

/** Extracts pointer coordinates and pointerId safely across PointerEvent, MouseEvent, and jsdom. */
export function readPointerEvent(ev: Event): PointerReading | null {
  if (!('clientX' in ev) || typeof ev.clientX !== 'number') return null;
  if (!('clientY' in ev) || typeof ev.clientY !== 'number') return null;
  const pointerId = 'pointerId' in ev && typeof ev.pointerId === 'number' ? ev.pointerId : 0;
  const isTouch = 'pointerType' in ev && ev.pointerType === 'touch';
  return { clientX: ev.clientX, clientY: ev.clientY, pointerId, isTouch };
}

