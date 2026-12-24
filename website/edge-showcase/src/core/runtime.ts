export const clamp = (v: number, a: number, b: number): number => Math.min(b, Math.max(a, v));
export const lerp = (a: number, b: number, t: number): number => a + (b - a) * t;
export const smooth = (a: number, b: number, v: number): number => {
  const t = clamp((v - a) / (b - a), 0, 1);
  return t * t * (3 - 2 * t);
};
export const easeIO = (t: number): number =>
  t < 0.5 ? 4 * t * t * t : 1 - Math.pow(-2 * t + 2, 3) / 2;

export const gauss = (): number => {
  let u = 0;
  let v = 0;
  while (!u) u = Math.random();
  while (!v) v = Math.random();
  return Math.sqrt(-2 * Math.log(u)) * Math.cos(2 * Math.PI * v);
};

export const prefersReducedMotion = (): boolean =>
  typeof window !== 'undefined' &&
  typeof window.matchMedia === 'function' &&
  window.matchMedia('(prefers-reduced-motion: reduce)').matches;

export const hasFinePointer = (): boolean =>
  typeof window !== 'undefined' &&
  typeof window.matchMedia === 'function' &&
  window.matchMedia('(pointer: fine)').matches;

export const devicePixelRatioClamped = (): number =>
  typeof window !== 'undefined' ? Math.min(window.devicePixelRatio || 1, 2) : 1;

export const $ = <T extends Element = Element>(s: string, r: ParentNode = document): T | null =>
  r.querySelector<T>(s);

export const $$ = <T extends Element = Element>(s: string, r: ParentNode = document): T[] => [
  ...r.querySelectorAll<T>(s),
];

export const mouse = {
  x: typeof window !== 'undefined' ? window.innerWidth / 2 : 0,
  y: typeof window !== 'undefined' ? window.innerHeight / 2 : 0,
  seen: false,
};

let pointerBound = false;
export function ensureGlobalPointerListener(): void {
  if (pointerBound || typeof window === 'undefined') return;
  pointerBound = true;
  window.addEventListener(
    'pointermove',
    (e) => {
      mouse.x = e.clientX;
      mouse.y = e.clientY;
      mouse.seen = true;
    },
    { passive: true },
  );
}

export type TickerFn = (t: number, dt: number) => void;

export class LifecycleRegistry {
  private readonly cleanups: Array<() => void> = [];
  private readonly activeTickers = new Set<TickerFn>();
  private readonly observedObservers = new WeakSet<IntersectionObserver>();
  private rafId = 0;
  private lastTime = 0;

  onCleanup(fn: () => void): void {
    this.cleanups.push(fn);
  }

  listen<K extends keyof WindowEventMap>(
    target: Window,
    type: K,
    listener: (ev: WindowEventMap[K]) => void,
    options?: AddEventListenerOptions | boolean,
  ): void;
  listen(
    target: EventTarget,
    type: string,
    listener: EventListenerOrEventListenerObject,
    options?: AddEventListenerOptions | boolean,
  ): void;
  listen(
    target: EventTarget,
    type: string,
    listener: EventListenerOrEventListenerObject,
    options?: AddEventListenerOptions | boolean,
  ): void {
    target.addEventListener(type, listener, options);
    this.cleanups.push(() => target.removeEventListener(type, listener, options));
  }

  observe(io: IntersectionObserver, target: Element): void {
    io.observe(target);
    if (!this.observedObservers.has(io)) {
      this.observedObservers.add(io);
      this.cleanups.push(() => {
        io.disconnect();
        this.observedObservers.delete(io);
      });
    }
  }

  observeResize(el: Element, fn: () => void): void {
    if (typeof ResizeObserver !== 'undefined') {
      let active = true;
      const ro = new ResizeObserver(() => {
        if (active) fn();
      });
      ro.observe(el);
      this.cleanups.push(() => {
        active = false;
        ro.disconnect();
      });
      return;
    }
    if (typeof window !== 'undefined') {
      this.listen(window, 'resize', fn);
    }
  }

  interval(fn: () => void, ms: number): void {
    const id = window.setInterval(fn, ms);
    this.cleanups.push(() => window.clearInterval(id));
  }

  timeout(fn: () => void, ms: number): number {
    const id = window.setTimeout(fn, ms);
    this.cleanups.push(() => window.clearTimeout(id));
    return id;
  }

  private addTicker(fn: TickerFn): void {
    const wasEmpty = this.activeTickers.size === 0;
    this.activeTickers.add(fn);
    if (wasEmpty && this.activeTickers.size > 0) {
      this.startLoop();
    }
  }

  private removeTicker(fn: TickerFn): void {
    this.activeTickers.delete(fn);
    if (this.activeTickers.size === 0) {
      this.stopLoop();
    }
  }

  private stopLoop(): void {
    if (this.rafId && typeof cancelAnimationFrame === 'function') {
      cancelAnimationFrame(this.rafId);
    }
    this.rafId = 0;
  }

  startLoop(): void {
    if (this.rafId || this.activeTickers.size === 0 || typeof requestAnimationFrame === 'undefined') return;
    this.lastTime = performance.now();
    const step = (now: number) => {
      if (!this.rafId || this.activeTickers.size === 0) {
        this.rafId = 0;
        return;
      }
      const dt = Math.min(48, Math.max(0, now - this.lastTime)) / 1000;
      this.lastTime = now;
      const t = now / 1000;
      for (const fn of this.activeTickers) fn(t, dt);
      if (this.activeTickers.size > 0 && this.rafId !== 0) {
        this.rafId = requestAnimationFrame(step);
      } else {
        this.rafId = 0;
      }
    };
    this.rafId = requestAnimationFrame(step);
  }

  whileVisible(el: Element, fn: TickerFn, margin = '120px'): void {
    if (typeof IntersectionObserver === 'undefined') {
      this.addTicker(fn);
      this.cleanups.push(() => this.removeTicker(fn));
      return;
    }
    let on = false;
    let cleaned = false;
    const io = new IntersectionObserver(
      (entries) => {
        if (cleaned) return;
        const entry = entries[entries.length - 1];
        if (entry?.isIntersecting && !on) {
          on = true;
          this.addTicker(fn);
        } else if (!entry?.isIntersecting && on) {
          on = false;
          this.removeTicker(fn);
        }
      },
      { rootMargin: margin },
    );
    io.observe(el);
    this.cleanups.push(() => {
      cleaned = true;
      on = false;
      io.disconnect();
      this.removeTicker(fn);
    });
  }

  disposeAll(): void {
    this.activeTickers.clear();
    this.stopLoop();
    while (this.cleanups.length) {
      const fn = this.cleanups.pop();
      try {
        fn?.();
      } catch {
        // Ignore teardown errors during rapid view swaps.
      }
    }
  }
}

export function svgUse(id: string): SVGSVGElement {
  const NS = 'http://www.w3.org/2000/svg';
  const svg = document.createElementNS(NS, 'svg');
  const use = document.createElementNS(NS, 'use');
  use.setAttribute('href', `#${id}`);
  svg.appendChild(use);
  return svg;
}

export function roundRectPath(
  ctx: CanvasRenderingContext2D,
  x: number,
  y: number,
  w: number,
  h: number,
  r: number,
): void {
  ctx.beginPath();
  if (typeof ctx.roundRect === 'function') {
    ctx.roundRect(x, y, w, h, r);
    return;
  }
  const rr = Math.max(0, Math.min(r, w / 2, h / 2));
  ctx.moveTo(x + rr, y);
  ctx.arcTo(x + w, y, x + w, y + h, rr);
  ctx.arcTo(x + w, y + h, x, y + h, rr);
  ctx.arcTo(x, y + h, x, y, rr);
  ctx.arcTo(x, y, x + w, y, rr);
  ctx.closePath();
}

export function escapeHtml(str: string): string {
  return str
    .replaceAll('&', '&amp;')
    .replaceAll('<', '&lt;')
    .replaceAll('>', '&gt;')
    .replaceAll('"', '&quot;')
    .replaceAll("'", '&#39;');
}
