import {
  ChangeDetectionStrategy,
  Component,
  OnDestroy,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { I18nService } from '../../core/i18n.service';
import { HERO_SLIDES, HeroSlide, ShapeKind } from '../../core/looma-data';
import { LiquidButtonComponent } from '../../shared/liquid-button.component';

const MASK_DATA_URIS: Record<ShapeKind, string> = {
  square: `url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 360 360'%3E%3Crect x='20' y='20' width='320' height='320' rx='64' fill='%23000'/%3E%3C/svg%3E")`,
  circle: `url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 360 360'%3E%3Ccircle cx='180' cy='180' r='160' fill='%23000'/%3E%3C/svg%3E")`,
  hexagon: `url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 360 360'%3E%3Cpath transform='translate(19.5 1.5)' d='M132.896 7.43243C149.932 -2.47747 170.922 -2.47748 187.958 7.43242L293.323 68.7223C310.359 78.6322 320.854 96.9465 320.854 116.766L320.854 239.346C320.854 259.166 310.359 277.48 293.323 287.39L187.958 348.68C170.922 358.59 149.932 358.59 132.896 348.68L27.5311 287.39C10.4948 277.48 0 259.166 0 239.346L0 116.766C0 96.9465 10.4948 78.6322 27.5311 68.7223L132.896 7.43243Z' fill='%23000'/%3E%3C/svg%3E")`,
  clover: `url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 360 360'%3E%3Cpath transform='translate(17 17)' d='M89.8477 0C119.388 0 145.597 14.1722 161.972 36.0494C162.482 36.7304 163.51 36.7304 164.02 36.0495C180.396 14.1731 206.605 0 236.145 0C285.764 0 325.989 39.988 325.989 89.3135C325.989 119.25 311.171 145.745 288.429 161.95C287.716 162.459 287.716 163.528 288.429 164.036C311.172 180.241 325.992 206.737 325.992 236.675C325.992 286 285.767 325.986 236.147 325.986C206.606 325.986 180.395 311.813 164.019 289.933C163.509 289.252 162.481 289.252 161.971 289.933C145.596 311.813 119.386 325.987 89.8447 325.987C40.2252 325.987 0 286.001 0 236.676C0 206.737 14.8197 180.24 37.5637 164.035C38.2774 163.527 38.2775 162.458 37.5638 161.949C14.8217 145.744 0 119.249 0 89.3115C0 39.986 40.2281 0 89.8477 0Z' fill='%23000'/%3E%3C/svg%3E")`,
  leaf: `url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 360 360'%3E%3Cpath transform='translate(7.5 3)' d='M140 0H297C323.51 0 345 21.4903 345 48V214C345 291.32 282.32 354 205 354H48C21.4903 354 0 332.51 0 306V140C0 62.6801 62.6801 0 140 0Z' fill='%23000'/%3E%3C/svg%3E")`,
};

const SLIDE_DURATION_MS = 6500;

@Component({
  selector: 'app-featured-hero',
  standalone: true,
  imports: [LiquidButtonComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section
      class="featured-hero"
      aria-label="Featured Looma capabilities carousel"
      (mouseenter)="paused.set(true)"
      (mouseleave)="paused.set(false)"
      (keydown.arrowLeft)="prev()"
      (keydown.arrowRight)="next()"
    >
      @for (slide of slides; track slide.id; let idx = $index) {
        <div
          role="group"
          class="featured-hero__mask"
          [class.is-active]="idx === activeIndex()"
          [class.is-prev]="idx === prevIndex()"
          [style.--mask-image-url]="maskFor(slide.mask)"
          [style.z-index]="idx === activeIndex() ? 3 : idx === prevIndex() ? 2 : 0"
          [attr.aria-hidden]="idx !== activeIndex()"
          [attr.aria-label]="'Slide ' + (idx + 1) + ' of ' + slides.length + ': ' + i18n.t(slide.title)"
        >
          <div class="featured-hero__container" [style.--hero-accent]="slide.accentColor">
            <div class="featured-hero__backdrop" aria-hidden="true">
              <div class="featured-hero__glow"></div>
              <div class="featured-hero__grid-lines"></div>
            </div>

            <!-- Phone Stage -->
            <div class="featured-hero__stage" aria-hidden="true">
              @if (slide.secondaryScreenshot) {
                <figure class="hero-phone hero-phone--secondary">
                  <img [src]="slide.secondaryScreenshot" [alt]="i18n.t(slide.title)" loading="eager" />
                </figure>
              }
              <figure class="hero-phone hero-phone--primary">
                @if (slide.videoSrc) {
                  <video
                    [muted]="true"
                    muted
                    playsinline
                    loop
                    autoplay
                    preload="metadata"
                    [poster]="slide.posterSrc || slide.screenshot"
                  >
                    <source [src]="slide.videoSrc" type="video/mp4" />
                  </video>
                } @else {
                  <img [src]="slide.screenshot" [alt]="i18n.t(slide.title)" loading="eager" />
                }
              </figure>
            </div>

            <div class="featured-hero__gradient"></div>

            <div class="featured-hero__text-container">
              <div class="featured-hero__copy">
                <span class="featured-hero__eyebrow">{{ i18n.t(slide.eyebrow) }}</span>
                <h1 class="featured-hero__heading">{{ i18n.t(slide.title) }}</h1>
                <p class="featured-hero__subheading">{{ i18n.t(slide.subtitle) }}</p>
                <div class="featured-hero__cta-wrap">
                  <app-liquid-button
                    [label]="i18n.t(slide.ctaLabel)"
                    [routerTo]="slide.route"
                    variant="hero"
                    icon="arrow_forward"
                  />
                  <span class="featured-hero__chip">{{ i18n.t(slide.tag) }}</span>
                </div>
              </div>
            </div>
          </div>
        </div>
      }

      <div role="group" aria-label="Featured slides controls" class="featured-hero__controls">
        <button
          type="button"
          class="featured-hero__button"
          (click)="prev()"
          [attr.aria-label]="i18n.t({ en: 'Previous highlight', zh: '上一个亮点' })"
        >
          <span class="material-symbols-outlined">arrow_back</span>
        </button>

        <div class="featured-hero__progress-container" role="tablist">
          @for (slide of slides; track slide.id; let idx = $index) {
            <button
              type="button"
              role="tab"
              class="featured-hero__progress"
              [attr.data-active]="idx === activeIndex()"
              [attr.aria-selected]="idx === activeIndex()"
              [attr.aria-label]="i18n.t(slide.title)"
              (click)="goTo(idx)"
            >
              <span class="featured-hero__progress-bg"></span>
              <span
                class="featured-hero__progress-fill"
                [style.width.%]="idx === activeIndex() ? progress() * 100 : idx < activeIndex() ? 100 : 0"
              ></span>
            </button>
          }
        </div>

        <button
          type="button"
          class="featured-hero__button"
          (click)="next()"
          [attr.aria-label]="i18n.t({ en: 'Next highlight', zh: '下一个亮点' })"
        >
          <span class="material-symbols-outlined">arrow_forward</span>
        </button>
      </div>
    </section>
  `,
  styles: [`
    .featured-hero {
      position: relative;
      overflow: clip;
      background: #0b0b0d;
      min-height: 64rem;
      height: 100dvh;
      color: #fff;
    }
    .featured-hero__mask {
      position: absolute;
      inset: 0;
      width: 100%;
      height: 100%;
      opacity: 0;
      pointer-events: none;
      -webkit-mask-position: center;
      mask-position: center;
      -webkit-mask-repeat: no-repeat;
      mask-repeat: no-repeat;
      -webkit-mask-size: 420%;
      mask-size: 420%;
      -webkit-mask-image: var(--mask-image-url);
      mask-image: var(--mask-image-url);
    }
    .featured-hero__mask.is-prev {
      opacity: 1;
    }
    .featured-hero__mask.is-active {
      opacity: 1;
      pointer-events: auto;
      animation: hero-mask-reveal 0.85s cubic-bezier(0.22, 1, 0.36, 1) forwards;
    }
    .featured-hero__container {
      position: relative;
      width: 100%;
      height: 100%;
      overflow: hidden;
      background: #0d0d10;
    }
    .featured-hero__backdrop {
      position: absolute;
      inset: 0;
      pointer-events: none;
    }
    .featured-hero__glow {
      position: absolute;
      inset: -20%;
      background:
        radial-gradient(circle at 72% 46%, color-mix(in srgb, var(--hero-accent, #258BFD) 38%, transparent) 0%, transparent 52%),
        radial-gradient(circle at 24% 25%, rgba(250, 68, 56, 0.16) 0%, transparent 45%),
        radial-gradient(circle at 46% 85%, rgba(25, 185, 78, 0.14) 0%, transparent 45%);
      filter: blur(42px);
    }
    .featured-hero__grid-lines {
      position: absolute;
      inset: 0;
      opacity: 0.14;
      background-image:
        linear-gradient(rgba(255, 255, 255, 0.08) 1px, transparent 1px),
        linear-gradient(90deg, rgba(255, 255, 255, 0.08) 1px, transparent 1px);
      background-size: 6.4rem 6.4rem;
      mask-image: radial-gradient(circle at center, #000 35%, transparent 82%);
    }

    .featured-hero__stage {
      position: absolute;
      inset: 0;
      max-width: 150rem;
      margin-inline: auto;
      pointer-events: none;
    }
    .hero-phone {
      position: absolute;
      border-radius: 3.2rem;
      overflow: hidden;
      border: 1px solid rgba(255, 255, 255, 0.16);
      background: #141418;
      box-shadow: 0 3.2rem 8rem rgba(0, 0, 0, 0.65);
    }
    .hero-phone img,
    .hero-phone video {
      display: block;
      width: 100%;
      height: 100%;
      object-fit: cover;
      object-position: top center;
    }
    .hero-phone--primary {
      right: 6%;
      top: 16%;
      width: clamp(19rem, 23vw, 31rem);
      aspect-ratio: 9 / 19.2;
      transform: rotate(3deg);
      opacity: 0.35;
    }
    .hero-phone--secondary {
      right: clamp(22rem, 25vw, 36rem);
      top: 24%;
      width: clamp(16rem, 19vw, 26rem);
      aspect-ratio: 9 / 19.2;
      transform: rotate(-6deg);
      opacity: 0.2;
    }
    @media (width > 64rem) {
      .hero-phone--primary { opacity: 0.96; right: 8%; top: 14%; }
      .hero-phone--secondary { opacity: 0.72; right: clamp(27rem, 26vw, 40rem); top: 23%; }
    }

    .featured-hero__gradient {
      position: absolute;
      inset: 0;
      z-index: 1;
      background: linear-gradient(180deg, rgba(0, 0, 0, 0.56) 0%, rgba(0, 0, 0, 0.2) 45%, rgba(0, 0, 0, 0.82) 100%);
    }
    @media (width > 64rem) {
      .featured-hero__gradient {
        background:
          linear-gradient(90deg, rgba(10, 10, 14, 0.9) 0%, rgba(10, 10, 14, 0.62) 52%, rgba(10, 10, 14, 0.18) 100%),
          linear-gradient(0deg, rgba(0, 0, 0, 0.76) 0%, transparent 32%);
      }
    }

    .featured-hero__text-container {
      position: relative;
      z-index: 2;
      max-width: 150rem;
      height: 100%;
      margin-inline: auto;
      padding: calc(var(--nav-height) + 2rem) var(--gl-inset) 12rem;
      display: flex;
      align-items: center;
    }
    @media (width > 64rem) {
      .featured-hero__text-container { padding-inline: 5.6rem; }
    }
    .featured-hero__copy {
      max-width: 72rem;
      display: flex;
      flex-direction: column;
      align-items: flex-start;
      gap: 1.8rem;
    }
    .featured-hero__eyebrow {
      font-family: var(--gl-font-mono);
      font-size: 1.25rem;
      letter-spacing: 0.08em;
      color: var(--hero-accent, #5e9bff);
      padding: 0.6rem 1.3rem;
      border-radius: 999rem;
      border: 1px solid color-mix(in srgb, var(--hero-accent, #5e9bff) 45%, transparent);
      background: rgba(255, 255, 255, 0.06);
      backdrop-filter: blur(10px);
    }
    .featured-hero__heading {
      font-family: var(--gl-font-sans);
      font-size: clamp(4.2rem, 8.2vw, 10.6rem);
      font-weight: 400;
      line-height: 1.02;
      letter-spacing: -0.03em;
      text-shadow: 0 0 24px rgba(0, 0, 0, 0.35);
    }
    .featured-hero__subheading {
      font-size: clamp(1.6rem, 1.8vw, 2.2rem);
      font-weight: 300;
      line-height: 1.45;
      color: rgba(243, 239, 234, 0.9);
      max-width: 58rem;
      text-wrap: balance;
    }
    .featured-hero__cta-wrap {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: 1.6rem;
      margin-top: 1.2rem;
    }
    .featured-hero__chip {
      font-family: var(--gl-font-mono);
      font-size: 1.3rem;
      color: rgba(255, 255, 255, 0.8);
      padding: 1.2rem 1.8rem;
      border-radius: 999rem;
      border: 1px solid rgba(255, 255, 255, 0.18);
      backdrop-filter: blur(10px);
    }

    .featured-hero__controls {
      position: absolute;
      z-index: 6;
      left: 0;
      right: 0;
      bottom: 2.8rem;
      padding-inline: var(--gl-inset);
      display: flex;
      align-items: center;
      justify-content: center;
      gap: 1.4rem;
    }
    @media (width > 64rem) {
      .featured-hero__controls { bottom: 4rem; }
    }
    .featured-hero__button {
      width: 5rem;
      height: 5rem;
      border-radius: 999rem;
      border: 2px solid rgba(255, 255, 255, 0.22);
      background: rgba(15, 15, 18, 0.35);
      backdrop-filter: blur(8px);
      color: #fff;
      display: inline-flex;
      align-items: center;
      justify-content: center;
      cursor: pointer;
      transition: background-color 0.2s ease, color 0.2s ease, border-color 0.2s ease;
    }
    @media (width > 64rem) {
      .featured-hero__button { width: 5.8rem; height: 5.8rem; }
    }
    .featured-hero__button:hover,
    .featured-hero__button:focus-visible {
      background: #f3efea;
      border-color: #f3efea;
      color: #1a1a1a;
    }
    .featured-hero__progress-container {
      display: flex;
      align-items: center;
      gap: 0.9rem;
      padding: 0.8rem 1.4rem;
    }
    .featured-hero__progress {
      position: relative;
      height: 0.8rem;
      width: 0.8rem;
      border: none;
      background: transparent;
      border-radius: 999rem;
      overflow: clip;
      cursor: pointer;
      transition: width 0.3s ease;
    }
    .featured-hero__progress[data-active="true"] {
      width: 5.2rem;
    }
    @media (width > 64rem) {
      .featured-hero__progress[data-active="true"] { width: 11.2rem; }
    }
    .featured-hero__progress-bg {
      position: absolute;
      inset: 0;
      background: #f3efea;
      opacity: 0.28;
    }
    .featured-hero__progress-fill {
      position: absolute;
      top: 0;
      left: 0;
      bottom: 0;
      background: #f3efea;
    }
  `],
})
export class FeaturedHeroComponent implements OnInit, OnDestroy {
  readonly i18n = inject(I18nService);
  readonly slides: HeroSlide[] = HERO_SLIDES;

  readonly activeIndex = signal(0);
  readonly prevIndex = signal(-1);
  readonly progress = signal(0);
  readonly paused = signal(false);

  private timerId = 0;
  private lastTick = 0;
  private elapsed = 0;

  ngOnInit(): void {
    this.lastTick = performance.now();
    this.timerId = requestAnimationFrame(this.tick);
  }

  ngOnDestroy(): void {
    if (this.timerId) cancelAnimationFrame(this.timerId);
  }

  maskFor(kind: ShapeKind): string {
    return MASK_DATA_URIS[kind];
  }

  goTo(index: number): void {
    const normalized = ((index % this.slides.length) + this.slides.length) % this.slides.length;
    if (normalized === this.activeIndex()) return;
    this.prevIndex.set(this.activeIndex());
    this.activeIndex.set(normalized);
    this.elapsed = 0;
    this.progress.set(0);
  }

  next(): void {
    this.goTo(this.activeIndex() + 1);
  }

  prev(): void {
    this.goTo(this.activeIndex() - 1);
  }

  private readonly tick = (now: number) => {
    const dt = Math.min(100, now - this.lastTick);
    this.lastTick = now;
    if (!this.paused()) {
      this.elapsed += dt;
      if (this.elapsed >= SLIDE_DURATION_MS) {
        this.next();
      } else {
        this.progress.set(this.elapsed / SLIDE_DURATION_MS);
      }
    }
    this.timerId = requestAnimationFrame(this.tick);
  };
}
