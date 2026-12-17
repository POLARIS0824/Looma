import {
  AfterViewInit,
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  OnDestroy,
  QueryList,
  ViewChild,
  ViewChildren,
  inject,
  signal,
} from '@angular/core';
import Matter from 'matter-js';
import { I18nService } from '../core/i18n.service';
import { ShapeKind } from '../core/looma-data';
import { ShapeComponent } from './shape.component';

interface PhysicsToken {
  id: string;
  kind: ShapeKind | 'looma-tile';
  color: string;
  size: number;
  xRatio: number;
  dropY: number;
  angle: number;
}

const TOKENS: PhysicsToken[] = [
  { id: 'hex-mint', kind: 'hexagon', color: '#48f08b', size: 132, xRatio: 0.12, dropY: -120, angle: -0.2 },
  { id: 'circle-blue', kind: 'circle', color: '#5e9bff', size: 118, xRatio: 0.24, dropY: -210, angle: 0.1 },
  { id: 'looma-badge', kind: 'looma-tile', color: '#ffffff', size: 126, xRatio: 0.36, dropY: -160, angle: 0.14 },
  { id: 'square-pink', kind: 'square', color: '#ffbdf9', size: 122, xRatio: 0.49, dropY: -260, angle: -0.26 },
  { id: 'clover-yellow', kind: 'clover', color: '#fcc934', size: 130, xRatio: 0.61, dropY: -140, angle: 0.3 },
  { id: 'leaf-coral', kind: 'leaf', color: '#ff8c67', size: 114, xRatio: 0.73, dropY: -220, angle: -0.15 },
  { id: 'mini-red', kind: 'circle', color: '#FA4438', size: 84, xRatio: 0.84, dropY: -170, angle: 0 },
  { id: 'mini-green', kind: 'hexagon', color: '#19B94E', size: 92, xRatio: 0.9, dropY: -280, angle: 0.22 },
  { id: 'mini-yellow', kind: 'square', color: '#FEC911', size: 88, xRatio: 0.18, dropY: -340, angle: -0.35 },
  { id: 'mini-blue', kind: 'clover', color: '#258BFD', size: 96, xRatio: 0.55, dropY: -360, angle: 0.4 },
];

@Component({
  selector: 'app-falling-elements',
  standalone: true,
  imports: [ShapeComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div
      #arenaEl
      class="falling-arena"
      [class.is-dragging]="dragging()"
      aria-hidden="true"
    >
      <button
        type="button"
        class="falling-reset"
        (click)="resetPhysics()"
      >
        <span class="material-symbols-outlined">refresh</span>
        {{ i18n.t({ en: 'Drop shapes', zh: '重新掉落' }) }}
      </button>

      <div class="falling-hint">
        {{ i18n.t({ en: 'Drag & toss Looma tokens', zh: '拖拽或抛掷几何图形' }) }}
      </div>

      @for (item of tokens; track item.id; let idx = $index) {
        <div
          #shapeEl
          class="svg-shape"
          [style.--i]="idx"
          [style.width.px]="item.size"
          [style.height.px]="item.size"
          [style.color]="item.color"
        >
          @if (item.kind === 'looma-tile') {
            <svg viewBox="18 18 72 72" class="shape shape--tile">
              <rect x="18" y="18" width="72" height="72" rx="20" fill="#FFFFFF" stroke="#DADCE0" stroke-width="0.9"/>
              <g fill="none" stroke-linecap="round">
                <path d="M 36.78,48.54 L 71.22,48.54" stroke-width="9.24" stroke="#FA4438"/>
                <path d="M 36.78,62.22 L 71.22,62.22" stroke-width="9.24" stroke="#19B94E"/>
                <path d="M 51.66,37.38 L 41.7,70.62" stroke-width="9.48" stroke="#258BFD"/>
                <path d="M 65.22,37.38 L 55.26,70.62" stroke-width="9.48" stroke="#FEC911"/>
              </g>
              <path d="M 44.75,43.92 L 41.98,53.16 L 51.88,53.16 L 54.65,43.92 Z" fill="#3B60D9"/>
              <path d="M 58.31,43.92 L 55.54,53.16 L 65.44,53.16 L 68.21,43.92 Z" fill="#FE9D0D"/>
              <path d="M 40.65,57.6 L 37.88,66.84 L 47.78,66.84 L 50.55,57.6 Z" fill="#1493AE"/>
              <path d="M 54.21,57.6 L 51.44,66.84 L 61.34,66.84 L 64.11,57.6 Z" fill="#96C31D"/>
            </svg>
          } @else {
            <app-shape [name]="item.kind" />
          }
        </div>
      }
    </div>
  `,
  styles: [`
    :host {
      display: block;
      position: relative;
      z-index: 0;
      width: 100%;
    }
    .falling-arena {
      position: relative;
      width: 100%;
      height: 36rem;
      overflow: hidden;
      touch-action: pan-y;
    }
    @media (width > 48rem) {
      .falling-arena { height: 42rem; }
    }
    @media (width > 64rem) {
      .falling-arena { height: 48rem; }
    }
    .falling-arena.is-dragging,
    .falling-arena.is-dragging .svg-shape {
      cursor: grabbing;
    }
    .svg-shape {
      position: absolute;
      top: 0;
      left: 0;
      transform-origin: center center;
      cursor: grab;
      will-change: transform;
      user-select: none;
      -webkit-user-select: none;
      animation: svg-shape-enter 1.1s cubic-bezier(0.22, 1, 0.36, 1) both;
      animation-delay: calc(var(--i, 0) * 60ms);
    }
    .svg-shape ::ng-deep svg {
      display: block;
      width: 100%;
      height: 100%;
      pointer-events: none;
    }
    .falling-reset {
      position: absolute;
      right: 1.2rem;
      top: 1.2rem;
      z-index: 5;
      display: inline-flex;
      align-items: center;
      gap: 0.5rem;
      padding: 0.7rem 1.4rem;
      border-radius: 999rem;
      border: 1.5px solid var(--gl-control-border);
      background: var(--gl-panel-bg);
      color: var(--gl-color-ink);
      font-family: var(--gl-font-mono);
      font-size: 1.15rem;
      font-weight: 500;
      cursor: pointer;
      transition: transform 0.2s ease, background-color 0.2s ease;
    }
    .falling-reset:hover { transform: translateY(-1px); }
    .falling-reset .material-symbols-outlined { font-size: 1.5rem; }
    .falling-hint {
      position: absolute;
      left: 1.2rem;
      top: 1.6rem;
      z-index: 4;
      font-family: var(--gl-font-mono);
      font-size: 1.15rem;
      letter-spacing: 0.04em;
      text-transform: uppercase;
      color: var(--gl-color-ink-muted);
      pointer-events: none;
    }
  `],
})
export class FallingElementsComponent implements AfterViewInit, OnDestroy {
  readonly i18n = inject(I18nService);
  readonly tokens = TOKENS;
  readonly dragging = signal(false);

  @ViewChild('arenaEl') private arenaRef?: ElementRef<HTMLDivElement>;
  @ViewChildren('shapeEl') private shapeEls?: QueryList<ElementRef<HTMLDivElement>>;

  private engine?: Matter.Engine;
  private bodies: Matter.Body[] = [];
  private walls: Matter.Body[] = [];
  private rafId = 0;
  private observer?: IntersectionObserver;
  private ro?: ResizeObserver;
  private initialized = false;

  ngAfterViewInit(): void {
    const arena = this.arenaRef?.nativeElement;
    if (!arena) return;

    if (typeof IntersectionObserver !== 'undefined') {
      this.observer = new IntersectionObserver(
        (entries) => {
          if (entries.some((e) => e.isIntersecting) && !this.initialized) {
            this.initialized = true;
            this.startPhysics();
          }
        },
        { threshold: 0.15 }
      );
      this.observer.observe(arena);
    } else {
      this.initialized = true;
      this.startPhysics();
    }

    if (typeof ResizeObserver !== 'undefined') {
      this.ro = new ResizeObserver(() => {
        if (this.initialized) this.updateWalls();
      });
      this.ro.observe(arena);
    }
  }

  ngOnDestroy(): void {
    this.observer?.disconnect();
    this.ro?.disconnect();
    if (this.rafId) cancelAnimationFrame(this.rafId);
    if (this.engine) {
      Matter.World.clear(this.engine.world, false);
      Matter.Engine.clear(this.engine);
    }
  }

  resetPhysics(): void {
    const arena = this.arenaRef?.nativeElement;
    if (!arena || !this.engine) return;
    const width = Math.max(320, arena.clientWidth);
    const scale = width < 640 ? 0.65 : 1;

    this.bodies.forEach((body, idx) => {
      const token = TOKENS[idx];
      Matter.Body.setPosition(body, {
        x: Math.max(60, Math.min(width - 60, token.xRatio * width)),
        y: token.dropY * scale - idx * 24,
      });
      Matter.Body.setVelocity(body, { x: (Math.random() - 0.5) * 2.5, y: 0 });
      Matter.Body.setAngularVelocity(body, (Math.random() - 0.5) * 0.05);
      Matter.Body.setAngle(body, token.angle);
    });
  }

  private startPhysics(): void {
    const arena = this.arenaRef?.nativeElement;
    if (!arena) return;

    const width = Math.max(320, arena.clientWidth);
    const height = Math.max(280, arena.clientHeight);
    const scale = width < 640 ? 0.68 : 1;

    const engine = Matter.Engine.create({
      gravity: { x: 0, y: 1.05, scale: 0.001 },
    });
    this.engine = engine;

    this.createWalls(width, height);

    this.bodies = TOKENS.map((token, idx) => {
      const r = (token.size * scale) / 2;
      const x = Math.max(r + 12, Math.min(width - r - 12, token.xRatio * width));
      const y = token.dropY * scale - idx * 18;
      const common = {
        restitution: 0.52,
        friction: 0.25,
        frictionAir: 0.012,
        angle: token.angle,
      };
      if (token.kind === 'circle') {
        return Matter.Bodies.circle(x, y, r * 0.88, common);
      }
      if (token.kind === 'hexagon') {
        return Matter.Bodies.polygon(x, y, 6, r * 0.88, common);
      }
      return Matter.Bodies.rectangle(x, y, r * 1.65, r * 1.65, {
        ...common,
        chamfer: { radius: r * 0.3 },
      });
    });

    Matter.Composite.add(engine.world, [...this.walls, ...this.bodies]);

    const mouse = Matter.Mouse.create(arena);
    const mouseConstraint = Matter.MouseConstraint.create(engine, {
      mouse,
      constraint: {
        stiffness: 0.18,
        render: { visible: false },
      },
    });
    // Allow natural page vertical scroll over empty arena space
    const mouseAny = mouse as unknown as { mousewheel?: EventListener };
    if (mouseAny.mousewheel) {
      mouse.element.removeEventListener('wheel', mouseAny.mousewheel);
    }

    Matter.Events.on(mouseConstraint, 'startdrag', () => this.dragging.set(true));
    Matter.Events.on(mouseConstraint, 'enddrag', () => this.dragging.set(false));

    Matter.Composite.add(engine.world, mouseConstraint);

    const elements = this.shapeEls?.toArray() ?? [];
    const tick = () => {
      Matter.Engine.update(engine, 1000 / 60);
      for (let i = 0; i < this.bodies.length; i++) {
        const body = this.bodies[i];
        const el = elements[i]?.nativeElement;
        if (!el) continue;
        const size = TOKENS[i].size * scale;
        el.style.width = `${size}px`;
        el.style.height = `${size}px`;
        el.style.transform = `translate3d(${body.position.x - size / 2}px, ${body.position.y - size / 2}px, 0) rotate(${body.angle}rad)`;
      }
      this.rafId = requestAnimationFrame(tick);
    };
    this.rafId = requestAnimationFrame(tick);
  }

  private createWalls(width: number, height: number): void {
    const t = 80;
    const opts = { isStatic: true, restitution: 0.4, friction: 0.4 };
    this.walls = [
      Matter.Bodies.rectangle(width / 2, height + t / 2 - 2, width + t * 2, t, opts),
      Matter.Bodies.rectangle(-t / 2, height / 2, t, height * 3, opts),
      Matter.Bodies.rectangle(width + t / 2, height / 2, t, height * 3, opts),
    ];
  }

  private updateWalls(): void {
    const arena = this.arenaRef?.nativeElement;
    if (!arena || !this.engine) return;
    const width = Math.max(320, arena.clientWidth);
    const height = Math.max(280, arena.clientHeight);
    Matter.Composite.remove(this.engine.world, this.walls);
    this.createWalls(width, height);
    Matter.Composite.add(this.engine.world, this.walls);
  }
}
