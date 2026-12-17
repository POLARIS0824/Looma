import { ChangeDetectionStrategy, Component, computed, effect, input, signal } from '@angular/core';
import { LabsCategory } from '../core/i18n.service';
import { ShapeKind } from '../core/looma-data';
import { ShapeComponent } from './shape.component';

const CATEGORY_SHAPES: Record<LabsCategory, [ShapeKind, ShapeKind, ShapeKind, ShapeKind]> = {
  all: ['hexagon', 'circle', 'square', 'clover'],
  create: ['square', 'square', 'square', 'square'],
  develop: ['hexagon', 'hexagon', 'hexagon', 'hexagon'],
  explore: ['clover', 'clover', 'clover', 'clover'],
  learn: ['circle', 'circle', 'circle', 'circle'],
};

@Component({
  selector: 'app-shapes-bg',
  standalone: true,
  imports: [ShapeComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div
      aria-hidden="true"
      class="bg-shapes gl-float"
      [attr.data-category]="category()"
      [class.is-entering]="entered()"
      [style.--shapes-rot]="rotDeg() + 'deg'"
    >
      @for (slot of [0, 1, 2, 3]; track slot) {
        <div
          class="bg-shapes__slot"
          [class]="'bg-shapes__slot bg-shapes__slot--' + slot"
          [class.is-morphing]="morphing()"
        >
          <app-shape [name]="shapes()[slot]" />
        </div>
      }
    </div>
  `,
  styles: [`
    :host { display: contents; }
    .bg-shapes {
      position: absolute;
      inset: 0;
      margin-inline: auto;
      max-width: var(--gl-content-max-width);
      pointer-events: none;
      z-index: -2;
      perspective: 1200px;
      overflow: hidden;
    }
    .bg-shapes .shape {
      display: block;
      width: 100%;
      height: auto;
      opacity: 0.28;
      transition: color 0.6s ease, opacity 0.5s ease;
    }
    .bg-shapes[data-category="create"] .shape { color: #ffbdf9; opacity: 0.45; }
    .bg-shapes[data-category="develop"] .shape { color: #48f08b; opacity: 0.14; }
    .bg-shapes[data-category="learn"] .shape { color: #5e9bff; opacity: 0.24; }
    .bg-shapes[data-category="explore"] .shape { color: #fcc934; opacity: 0.34; }

    .bg-shapes__slot {
      position: absolute;
      width: var(--slot-size);
      aspect-ratio: 1;
      rotate: calc(var(--slot-tilt, 0deg) + var(--slot-rot-sign, 1) * var(--morph-twist, 0deg));
      translate: -50% -50%;
      transform: rotateY(var(--shapes-rot, 0deg));
      transform-origin: center;
      transform-style: preserve-3d;
      contain: layout style;
      transition: transform 0.9s cubic-bezier(0.65, 0, 0.35, 1);
      --slot-size: max(42%, 34rem);
    }
    .bg-shapes__slot.is-morphing {
      animation: shape-morph 0.9s cubic-bezier(0.65, 0, 0.35, 1) forwards;
    }
    .bg-shapes__slot--0 { top: 22%; left: 82%; --slot-tilt: -18deg; --slot-enter-delay: 0ms; --slot-rot-sign: 1; }
    .bg-shapes__slot--1 { top: 38%; left: 8%; --slot-tilt: 22deg; --slot-enter-delay: 0.17s; --slot-rot-sign: -1; }
    .bg-shapes__slot--2 { top: 56%; left: 94%; --slot-tilt: -25deg; --slot-enter-delay: 0.36s; --slot-rot-sign: 1; }
    .bg-shapes__slot--3 { top: 74%; left: 10%; --slot-tilt: 0deg; --slot-enter-delay: 0.54s; --slot-rot-sign: -1; }

    .bg-shapes.is-entering .bg-shapes__slot {
      animation: bg-shape-enter 1.5s cubic-bezier(0.16, 1, 0.3, 1) var(--slot-enter-delay, 0ms) both;
    }
    .bg-shapes .bg-shapes__slot--0 .shape {
      --gl-float-duration: 8s; --gl-float-amp-x: 6.5rem; --gl-float-amp-y: 9rem; --gl-float-amp-r: 24deg; --gl-float-phase: -1.3s;
    }
    .bg-shapes .bg-shapes__slot--1 .shape {
      --gl-float-duration: 9.5s; --gl-float-amp-x: -7.5rem; --gl-float-amp-y: 8rem; --gl-float-amp-r: -22deg; --gl-float-phase: -3.8s;
    }
    .bg-shapes .bg-shapes__slot--2 .shape {
      --gl-float-duration: 10.5s; --gl-float-amp-x: 8.5rem; --gl-float-amp-y: 10rem; --gl-float-amp-r: 28deg; --gl-float-phase: -5.2s;
    }
    .bg-shapes .bg-shapes__slot--3 .shape {
      --gl-float-duration: 8.5s; --gl-float-amp-x: -6.5rem; --gl-float-amp-y: 11rem; --gl-float-amp-r: -24deg; --gl-float-phase: -7.4s;
    }
  `],
})
export class ShapesBgComponent {
  readonly category = input<LabsCategory>('all');
  readonly shapes = computed(() => CATEGORY_SHAPES[this.category()]);
  readonly entered = signal(true);
  readonly morphing = signal(false);
  readonly rotDeg = signal(0);

  private prevCategory: LabsCategory | null = null;
  private morphTimer: ReturnType<typeof setTimeout> | null = null;

  constructor() {
    effect(() => {
      const cat = this.category();
      if (this.prevCategory !== null && this.prevCategory !== cat) {
        this.rotDeg.update((r) => r + 180);
        this.morphing.set(false);
        queueMicrotask(() => this.morphing.set(true));
        if (this.morphTimer) clearTimeout(this.morphTimer);
        this.morphTimer = setTimeout(() => this.morphing.set(false), 920);
      }
      this.prevCategory = cat;
    });
  }
}
