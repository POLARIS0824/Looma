import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  ViewChild,
  inject,
} from '@angular/core';
import { I18nService } from '../../core/i18n.service';
import { GRADUATION_ITEMS } from '../../core/looma-data';
import { LiquidButtonComponent } from '../../shared/liquid-button.component';

@Component({
  selector: 'app-graduation-carousel',
  standalone: true,
  imports: [LiquidButtonComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="graduation" aria-label="Architecture and capability deep dives">
      <div class="graduation__inner">
        <h2 class="graduation__headline gl-difference-ink">
          {{ i18n.t({
            en: 'From plain files to connected knowledge',
            zh: '从纯文本文件到互联知识网络'
          }) }}
        </h2>
        <p class="graduation__description gl-difference-ink">
          {{ i18n.t({
            en: 'Hover or tap any card to see how Looma pairs Obsidian portability with on-device CPU intelligence.',
            zh: '悬停或点击卡片，查看 Looma 如何把 Obsidian 可迁移性与手机端侧语义检索融为一体。'
          }) }}
        </p>

        <div #trackEl class="graduation-carousel__track">
          @for (item of items; track item.id) {
            <article class="graduation-card" [style.--grad-accent]="item.accent">
              <img class="graduation-card__media" [src]="item.image" [alt]="i18n.t(item.headline)" loading="lazy" />
              <div class="graduation-card__pills">
                <span class="graduation-card__pill">{{ i18n.t(item.origin) }}</span>
                <span class="graduation-card__pill graduation-card__pill--arrow">
                  <span class="material-symbols-outlined">arrow_forward</span>
                </span>
                <span class="graduation-card__pill graduation-card__pill--dest">{{ i18n.t(item.destination) }}</span>
              </div>

              <h3 class="graduation-card__headline">{{ i18n.t(item.headline) }}</h3>

              <div class="graduation-card__description">
                <p class="graduation-card__description-text">{{ i18n.t(item.description) }}</p>
              </div>

              <div class="graduation-card__cta-wrap">
                <app-liquid-button
                  [label]="i18n.t(item.ctaLabel)"
                  [routerTo]="item.route"
                  variant="outline"
                />
              </div>
            </article>
          }
        </div>

        <div class="graduation-carousel__controls">
          <button
            type="button"
            class="graduation-carousel__control"
            (click)="scrollBy(-1)"
            [attr.aria-label]="i18n.t({ en: 'Scroll previous', zh: '向左滚动' })"
          >
            <span class="material-symbols-outlined">arrow_back</span>
          </button>
          <button
            type="button"
            class="graduation-carousel__control"
            (click)="scrollBy(1)"
            [attr.aria-label]="i18n.t({ en: 'Scroll next', zh: '向右滚动' })"
          >
            <span class="material-symbols-outlined">arrow_forward</span>
          </button>
        </div>
      </div>
    </section>
  `,
  styles: [`
    .graduation {
      position: relative;
      padding-inline: var(--gl-inset);
      padding-block: 6rem 2rem;
    }
    @media (width > 64rem) {
      .graduation { padding-block: 11rem 2rem; }
    }
    .graduation__inner {
      max-width: 146rem;
      margin-inline: auto;
      display: flex;
      flex-direction: column;
      align-items: center;
      text-align: center;
    }
    .graduation__headline {
      max-width: 78rem;
      font-family: var(--gl-font-sans);
      font-size: clamp(3.2rem, 5.4vw, 6rem);
      font-weight: 500;
      line-height: 1.1;
      letter-spacing: -0.02em;
      text-wrap: balance;
    }
    .graduation__description {
      margin-top: 2rem;
      max-width: 72rem;
      font-size: clamp(1.6rem, 2vw, 2.2rem);
      line-height: 1.38;
      color: var(--gl-color-ink-muted);
    }
    .graduation-carousel__track {
      width: 100%;
      margin-top: 5.6rem;
      display: grid;
      grid-auto-flow: column;
      grid-auto-columns: min(34rem, 84vw);
      gap: 2.4rem;
      overflow-x: auto;
      scroll-snap-type: x mandatory;
      scrollbar-width: none;
      padding-block: 1rem;
    }
    .graduation-carousel__track::-webkit-scrollbar { display: none; }
    @media (width > 64rem) {
      .graduation-carousel__track {
        grid-auto-columns: 44rem;
        gap: 3.4rem;
        margin-top: 7.2rem;
      }
    }

    .graduation-card {
      --overlay-stop-start: 12%;
      --overlay-alpha-start: 0.44;
      --overlay-stop-end: 82%;
      --overlay-alpha-end: 0.95;
      position: relative;
      display: flex;
      flex-direction: column;
      min-height: 46rem;
      padding: 2.4rem;
      border-radius: 2.8rem;
      overflow: hidden;
      background: #141418;
      color: #fff;
      text-align: left;
      scroll-snap-align: start;
      isolation: isolate;
    }
    @media (width > 64rem) {
      .graduation-card {
        min-height: 60rem;
        padding: 3rem;
        border-radius: 4rem;
      }
    }
    .graduation-card::after {
      content: "";
      position: absolute;
      inset: 0;
      z-index: 1;
      pointer-events: none;
      background: linear-gradient(
        180deg,
        rgba(10, 10, 14, var(--overlay-alpha-start)) var(--overlay-stop-start),
        rgba(10, 10, 14, var(--overlay-alpha-end)) var(--overlay-stop-end)
      );
      transition:
        --overlay-stop-start 0.45s cubic-bezier(0.16, 1, 0.3, 1),
        --overlay-alpha-start 0.45s cubic-bezier(0.16, 1, 0.3, 1),
        --overlay-stop-end 0.45s cubic-bezier(0.16, 1, 0.3, 1),
        --overlay-alpha-end 0.45s cubic-bezier(0.16, 1, 0.3, 1);
    }
    .graduation-card:hover::after,
    .graduation-card:focus-within::after {
      --overlay-stop-start: 6%;
      --overlay-alpha-start: 0.56;
      --overlay-stop-end: 78%;
      --overlay-alpha-end: 0.97;
    }
    .graduation-card__media {
      position: absolute;
      inset: 0;
      z-index: 0;
      width: 100%;
      height: 100%;
      object-fit: cover;
      object-position: top center;
      opacity: 0.78;
      transition: transform 0.6s cubic-bezier(0.16, 1, 0.3, 1);
    }
    .graduation-card:hover .graduation-card__media {
      transform: scale(1.04);
    }
    .graduation-card__pills,
    .graduation-card__headline,
    .graduation-card__description,
    .graduation-card__cta-wrap {
      position: relative;
      z-index: 2;
    }
    .graduation-card__pills {
      display: flex;
      flex-wrap: wrap;
      gap: 0.7rem;
      align-items: center;
    }
    .graduation-card__pill {
      display: inline-flex;
      align-items: center;
      padding: 0.8rem 1.4rem;
      border-radius: 999rem;
      background: rgba(16, 16, 22, 0.68);
      color: #F5F2EC;
      border: 1px solid rgba(255, 255, 255, 0.22);
      backdrop-filter: blur(14px);
      -webkit-backdrop-filter: blur(14px);
      font-size: 1.25rem;
      font-weight: 500;
    }
    .graduation-card__pill--arrow {
      padding: 0.65rem;
    }
    .graduation-card__pill--arrow .material-symbols-outlined { font-size: 1.5rem; }
    .graduation-card__pill--dest {
      background: rgba(16, 16, 22, 0.82);
      color: #FFFFFF;
      border: 1.5px solid color-mix(in srgb, var(--grad-accent, #5e9bff) 75%, #fff);
    }

    .graduation-card__headline {
      margin-top: auto;
      font-family: var(--gl-font-sans);
      font-size: clamp(2.8rem, 3vw, 3.8rem);
      font-weight: 400;
      line-height: 1.1;
      letter-spacing: -0.02em;
      --headline-lift: 2.2rem;
      transform: translateY(0);
      margin-bottom: 0;
      transition: transform 1.2s var(--gl-spring-curve), margin-bottom 0.25s ease;
    }
    @media (hover: hover) {
      .graduation-card__description {
        display: grid;
        grid-template-rows: 0fr;
        margin-top: 0;
        transition: grid-template-rows 0.28s ease, margin-top 0.28s ease;
      }
      .graduation-card__description-text {
        --desc-mask-stop: 40%;
        overflow: hidden;
        min-height: 0;
        opacity: 0;
        font-size: 1.65rem;
        line-height: 1.45;
        color: rgba(243, 239, 234, 0.9);
        -webkit-mask-image: linear-gradient(180deg, #000 0%, #000 var(--desc-mask-stop), transparent 100%);
        mask-image: linear-gradient(180deg, #000 0%, #000 var(--desc-mask-stop), transparent 100%);
        transition: opacity 0.16s ease, --desc-mask-stop 0.16s ease;
      }
      .graduation-card:hover .graduation-card__headline,
      .graduation-card:focus-within .graduation-card__headline {
        transform: translateY(calc(-1 * var(--headline-lift)));
        margin-bottom: calc(-1 * var(--headline-lift));
      }
      .graduation-card:hover .graduation-card__description,
      .graduation-card:focus-within .graduation-card__description {
        grid-template-rows: 1fr;
        margin-top: 1.4rem;
        transition: grid-template-rows 0.55s cubic-bezier(0.16, 1, 0.3, 1), margin-top 0.6s cubic-bezier(0.16, 1, 0.3, 1);
      }
      .graduation-card:hover .graduation-card__description-text,
      .graduation-card:focus-within .graduation-card__description-text {
        --desc-mask-stop: 100%;
        opacity: 1;
        transition: opacity 0.4s cubic-bezier(0.16, 1, 0.3, 1) 70ms, --desc-mask-stop 0.45s cubic-bezier(0.16, 1, 0.3, 1) 70ms;
      }
    }
    @media (hover: none) {
      .graduation-card__description { margin-top: 1.2rem; }
      .graduation-card__description-text { font-size: 1.5rem; color: rgba(243, 239, 234, 0.9); }
    }

    .graduation-card__cta-wrap { margin-top: 2.2rem; }

    .graduation-carousel__controls {
      display: flex;
      justify-content: center;
      gap: 1.2rem;
      margin-top: 3.6rem;
    }
    .graduation-carousel__control {
      width: 5.4rem;
      height: 5.4rem;
      border-radius: 999rem;
      border: 2px solid var(--gl-control-border);
      background: transparent;
      color: var(--gl-color-ink);
      display: inline-flex;
      align-items: center;
      justify-content: center;
      cursor: pointer;
      transition: background-color 0.2s ease, transform 0.2s ease;
    }
    .graduation-carousel__control:hover {
      background: var(--gl-cat-accent-soft);
      transform: scale(1.05);
    }
  `],
})
export class GraduationCarouselComponent {
  readonly i18n = inject(I18nService);
  readonly items = GRADUATION_ITEMS;

  @ViewChild('trackEl') private trackRef?: ElementRef<HTMLDivElement>;

  scrollBy(direction: number): void {
    const track = this.trackRef?.nativeElement;
    if (!track) return;
    track.scrollBy({ left: direction * 460, behavior: 'smooth' });
  }
}
