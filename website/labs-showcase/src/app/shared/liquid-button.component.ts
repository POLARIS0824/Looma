import { NgTemplateOutlet } from '@angular/common';
import {
  AfterViewInit,
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  OnDestroy,
  ViewChild,
  computed,
  input,
  output,
  signal,
} from '@angular/core';
import { RouterLink } from '@angular/router';

@Component({
  selector: 'app-liquid-button',
  standalone: true,
  imports: [RouterLink, NgTemplateOutlet],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (routerTo()) {
      <a
        #hostEl
        [routerLink]="routerTo()"
        class="liquid-btn is-liquid gl-roll-trigger"
        [class]="'liquid-btn is-liquid gl-roll-trigger liquid-btn--' + variant() + (active() ? ' is-active' : '')"
        [attr.data-liquid-hover]="hovered()"
        [attr.aria-label]="ariaLabel() || label()"
        (mouseenter)="onEnter()"
        (mouseleave)="onLeave()"
        (mousemove)="onMove($event)"
      >
        <ng-container *ngTemplateOutlet="innerContent" />
      </a>
    } @else if (href()) {
      <a
        #hostEl
        [href]="href()"
        target="_blank"
        rel="noopener noreferrer"
        class="liquid-btn is-liquid gl-roll-trigger"
        [class]="'liquid-btn is-liquid gl-roll-trigger liquid-btn--' + variant() + (active() ? ' is-active' : '')"
        [attr.data-liquid-hover]="hovered()"
        [attr.aria-label]="ariaLabel() || label()"
        (mouseenter)="onEnter()"
        (mouseleave)="onLeave()"
        (mousemove)="onMove($event)"
      >
        <ng-container *ngTemplateOutlet="innerContent" />
      </a>
    } @else {
      <button
        #hostEl
        type="button"
        class="liquid-btn is-liquid gl-roll-trigger"
        [class]="'liquid-btn is-liquid gl-roll-trigger liquid-btn--' + variant() + (active() ? ' is-active' : '')"
        [attr.data-liquid-hover]="hovered()"
        [attr.aria-pressed]="active()"
        [attr.aria-label]="ariaLabel() || label()"
        (click)="pressed.emit()"
        (mouseenter)="onEnter()"
        (mouseleave)="onLeave()"
        (mousemove)="onMove($event)"
      >
        <ng-container *ngTemplateOutlet="innerContent" />
      </button>
    }

    <ng-template #innerContent>
      <svg class="liquid-button__svg" [attr.viewBox]="'0 0 ' + boxW() + ' ' + boxH()" preserveAspectRatio="none" aria-hidden="true">
        <path [attr.d]="pillPath()" />
      </svg>
      <span class="gl-roll-stack">
        <span class="gl-roll-text gl-roll-text--default" aria-hidden="true">
          @for (ch of chars(); track $index) {
            <span class="gl-roll-char" [style.--i]="$index">{{ ch === ' ' ? '\u00A0' : ch }}</span>
          }
          @if (icon()) {
            <span class="gl-roll-char liquid-btn__icon material-symbols-outlined" [style.--i]="chars().length">{{ icon() }}</span>
          }
        </span>
        <span class="gl-roll-text gl-roll-text--hover" aria-hidden="true">
          @for (ch of chars(); track $index) {
            <span class="gl-roll-char" [style.--i]="$index">{{ ch === ' ' ? '\u00A0' : ch }}</span>
          }
          @if (icon()) {
            <span class="gl-roll-char liquid-btn__icon material-symbols-outlined" [style.--i]="chars().length">{{ icon() }}</span>
          }
        </span>
        <span class="sr-only">{{ label() }}</span>
      </span>
    </ng-template>
  `,
  styles: [`
    :host { display: inline-block; }
    .liquid-btn {
      display: inline-flex;
      align-items: center;
      justify-content: center;
      cursor: pointer;
      border: none;
      background: transparent;
      border-radius: 999rem;
      padding: 1.5rem 3.2rem;
      font-family: var(--gl-font-sans);
      font-size: 1.6rem;
      font-weight: 500;
      line-height: 1.1;
      white-space: nowrap;
      isolation: isolate;
      transition: color var(--gl-transition-base), transform 0.25s cubic-bezier(0.22, 1, 0.36, 1);
      --liquid-fill: #F3EFEA;
      --liquid-stroke: transparent;
      --liquid-stroke-width: 0;
      color: #323232;
    }
    @media (width > 64rem) {
      .liquid-btn {
        padding: 1.85rem 3.8rem;
        font-size: 1.85rem;
      }
    }
    .liquid-btn:focus-visible {
      outline: 2px solid currentColor;
      outline-offset: 4px;
    }
    .liquid-btn:active {
      transform: scale(0.97);
    }
    .liquid-btn--hero[data-liquid-hover="true"] {
      --liquid-fill: #000;
      color: #fff;
    }
    .liquid-btn--soft {
      --liquid-fill: var(--gl-cat-accent-soft);
      color: var(--gl-cat-on-accent-soft);
    }
    .liquid-btn--soft[data-liquid-hover="true"] {
      --liquid-fill: var(--gl-cat-accent);
      color: var(--gl-cat-on-accent);
    }
    .liquid-btn--outline {
      --liquid-fill: transparent;
      --liquid-stroke: rgba(245, 242, 236, 0.78);
      --liquid-stroke-width: 2.2px;
      color: #F5F2EC;
    }
    .liquid-btn--outline[data-liquid-hover="true"] {
      --liquid-fill: #F3EFEA;
      --liquid-stroke: #F3EFEA;
      color: #1A1A1A;
    }
    .liquid-btn--dark {
      --liquid-fill: #1A1A1A;
      color: #F5F2EC;
    }
    .liquid-btn--dark[data-liquid-hover="true"] {
      --liquid-fill: var(--gl-cat-accent);
      color: var(--gl-cat-on-accent);
    }
    .liquid-btn__icon {
      font-size: 1.8rem;
      margin-left: 0.6rem;
    }
  `],
})
export class LiquidButtonComponent implements AfterViewInit, OnDestroy {
  readonly label = input.required<string>();
  readonly icon = input<string>('');
  readonly routerTo = input<string | null>(null);
  readonly href = input<string | null>(null);
  readonly ariaLabel = input<string | null>(null);
  readonly variant = input<'hero' | 'soft' | 'outline' | 'dark'>('hero');
  readonly active = input<boolean>(false);
  readonly pressed = output<void>();

  @ViewChild('hostEl') private hostEl?: ElementRef<HTMLElement>;

  readonly chars = computed(() => Array.from(this.label()));
  readonly hovered = signal(false);
  readonly boxW = signal(220);
  readonly boxH = signal(60);
  private readonly bulge = signal(0);
  private readonly pointerNormX = signal(0.5);
  private readonly pointerNormY = signal(0.5);

  readonly pillPath = computed(() => {
    const w = Math.max(40, this.boxW());
    const h = Math.max(24, this.boxH());
    const r = h / 2;
    const b = this.bulge();
    const px = this.pointerNormX();
    const py = this.pointerNormY();
    const topBulge = b * (1.2 - py);
    const botBulge = b * (0.2 + py);
    const cx = r + (w - 2 * r) * px;

    return [
      `M ${r},0`,
      `Q ${cx},${-topBulge} ${w - r},0`,
      `A ${r},${r} 0 0 1 ${w - r},${h}`,
      `Q ${cx},${h + botBulge} ${r},${h}`,
      `A ${r},${r} 0 0 1 ${r},0`,
      'Z',
    ].join(' ');
  });

  private ro?: ResizeObserver;
  private rafId = 0;
  private targetBulge = 0;

  ngAfterViewInit(): void {
    const el = this.hostEl?.nativeElement;
    if (!el || typeof ResizeObserver === 'undefined') return;
    const measure = () => {
      const rect = el.getBoundingClientRect();
      if (rect.width > 0 && rect.height > 0) {
        this.boxW.set(Math.round(rect.width));
        this.boxH.set(Math.round(rect.height));
      }
    };
    measure();
    this.ro = new ResizeObserver(measure);
    this.ro.observe(el);
  }

  ngOnDestroy(): void {
    this.ro?.disconnect();
    if (this.rafId) cancelAnimationFrame(this.rafId);
  }

  onEnter(): void {
    this.hovered.set(true);
    this.targetBulge = 4.5;
    this.animateBulge();
  }

  onLeave(): void {
    this.hovered.set(false);
    this.targetBulge = 0;
    this.animateBulge();
  }

  onMove(event: MouseEvent): void {
    const el = this.hostEl?.nativeElement;
    if (!el) return;
    const rect = el.getBoundingClientRect();
    if (rect.width > 0 && rect.height > 0) {
      this.pointerNormX.set(Math.max(0.15, Math.min(0.85, (event.clientX - rect.left) / rect.width)));
      this.pointerNormY.set(Math.max(0.1, Math.min(0.9, (event.clientY - rect.top) / rect.height)));
    }
  }

  private animateBulge(): void {
    if (this.rafId) cancelAnimationFrame(this.rafId);
    const step = () => {
      const current = this.bulge();
      const diff = this.targetBulge - current;
      if (Math.abs(diff) < 0.08) {
        this.bulge.set(this.targetBulge);
        return;
      }
      this.bulge.set(current + diff * 0.22);
      this.rafId = requestAnimationFrame(step);
    };
    this.rafId = requestAnimationFrame(step);
  }
}
