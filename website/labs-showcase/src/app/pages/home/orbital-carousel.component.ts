import {
  ChangeDetectionStrategy,
  Component,
  HostListener,
  OnDestroy,
  computed,
  effect,
  inject,
  signal,
} from '@angular/core';
import { I18nService, LabsCategory } from '../../core/i18n.service';
import { CATEGORIES, EXPERIMENT_CARDS, ExperimentCard } from '../../core/looma-data';
import { LiquidButtonComponent } from '../../shared/liquid-button.component';

@Component({
  selector: 'app-orbital-carousel',
  standalone: true,
  imports: [LiquidButtonComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div
      role="region"
      class="home-carousel"
      [class]="'home-carousel ' + i18n.category()"
      [class.home-carousel--dark]="i18n.category() === 'develop'"
      aria-label="Looma interactive experiment cards"
    >
      <div id="about" class="home-carousel__about-container gl-difference-ink">
        <p class="home-carousel__about-eyebrow">
          {{ i18n.t({ en: 'LOCAL-FIRST ANDROID MARKDOWN LAB', zh: '本地优先 · ANDROID 端侧笔记实验室' }) }}
        </p>
        <p class="home-carousel__about-subheading">
          {{ i18n.t({
            en: 'Your notes stay plain .md files in a folder you pick. Open the same folder in Obsidian and nothing changes.',
            zh: '每篇笔记都是你选定文件夹里的纯 .md 文件。用 Obsidian 打开同一个目录，一切丝毫无损。'
          }) }}
        </p>
      </div>

      <h2 id="experiments" class="home-carousel__title gl-difference-ink">
        {{ i18n.t(activeCategoryMeta().heading) }}
      </h2>

      <!-- Curved Orbital Carousel -->
      <section
        tabindex="0"
        class="home-carousel__container"
        [class.is-dragging]="dragging()"
        aria-label="Capabilities orbital carousel. Use arrow keys or drag to browse."
        (pointerdown)="onPointerDown($event)"
        (keydown.arrowLeft)="step(-1)"
        (keydown.arrowRight)="step(1)"
      >
        <div class="home-carousel__arc">
          @for (card of visibleCards(); track card.id; let idx = $index) {
            <article
              class="carousel-card"
              [class.carousel-card--dark]="card.dark"
              [class.is-centered]="idx === activeCardIndex()"
              [style.transform]="cardTransform(idx)"
              [style.opacity]="cardOpacity(idx)"
              [style.z-index]="100 - Math.abs(idx - activeCardIndex())"
              (click)="onCardClick(idx, card)"
            >
              <div class="carousel-card__image">
                <img [src]="card.image" [alt]="i18n.t(card.title)" loading="lazy" draggable="false" />
              </div>
              <div class="carousel-card__content">
                <span class="carousel-card__badge">{{ i18n.t(card.badge) }}</span>
                <h3 class="carousel-card__content__title">{{ i18n.t(card.title) }}</h3>
                <p class="carousel-card__content__subtitle">{{ i18n.t(card.subtitle) }}</p>
                <div class="carousel-card__actions">
                  <button
                    type="button"
                    class="carousel-card__cta"
                    (click)="$event.stopPropagation(); selectedCard.set(card)"
                  >
                    <span>{{ i18n.t(card.ctaLabel) }}</span>
                    <span class="material-symbols-outlined carousel-card__cta__icon">north_east</span>
                  </button>
                </div>
              </div>
            </article>
          }
        </div>
      </section>

      <div class="home-carousel__controls">
        <button
          type="button"
          class="home-carousel__button"
          [disabled]="activeCardIndex() <= 0"
          (click)="step(-1)"
          [attr.aria-label]="i18n.t({ en: 'Previous card', zh: '上一张卡片' })"
        >
          <span class="material-symbols-outlined">arrow_back</span>
        </button>
        <span class="home-carousel__counter">
          {{ activeCardIndex() + 1 }} / {{ visibleCards().length }}
        </span>
        <button
          type="button"
          class="home-carousel__button"
          [disabled]="activeCardIndex() >= visibleCards().length - 1"
          (click)="step(1)"
          [attr.aria-label]="i18n.t({ en: 'Next card', zh: '下一张卡片' })"
        >
          <span class="material-symbols-outlined">arrow_forward</span>
        </button>
      </div>

      <!-- Category Morphing Filter Pills -->
      <div class="categories" role="tablist" aria-label="Filter Looma capabilities">
        <div class="categories__wrapper">
          @for (cat of categories; track cat.key) {
            <button
              type="button"
              role="tab"
              class="categories__button"
              [class]="cat.buttonClass"
              [class.active]="i18n.category() === cat.key"
              [attr.aria-selected]="i18n.category() === cat.key"
              (click)="selectCategory(cat.key)"
            >
              {{ i18n.t(cat.label) }}
            </button>
          }
        </div>
      </div>

      <!-- Labs-style Detail Drawer / Modal when inspecting a card -->
      @if (selectedCard(); as card) {
        <div class="card-modal-backdrop" (click)="selectedCard.set(null)">
          <div
            class="card-modal"
            role="dialog"
            aria-modal="true"
            [attr.aria-label]="i18n.t(card.title)"
            (click)="$event.stopPropagation()"
          >
            <button
              type="button"
              class="card-modal__close"
              (click)="selectedCard.set(null)"
              [attr.aria-label]="i18n.t({ en: 'Close', zh: '关闭' })"
            >
              <span class="material-symbols-outlined">close</span>
            </button>

            <div class="card-modal__grid">
              <div class="card-modal__media">
                <img [src]="card.image" [alt]="i18n.t(card.title)" />
              </div>
              <div class="card-modal__body">
                <span class="gl-pill-badge">{{ i18n.t(card.badge) }}</span>
                <h3>{{ i18n.t(card.title) }}</h3>
                <p class="card-modal__summary">{{ i18n.t(card.details.summary) }}</p>
                <ul class="card-modal__list">
                  @for (bullet of card.details.bullets; track $index) {
                    <li>
                      <span class="material-symbols-outlined">check_circle</span>
                      <span>{{ i18n.t(bullet) }}</span>
                    </li>
                  }
                </ul>
                <div class="card-modal__chips">
                  @for (tech of card.details.tech; track tech) {
                    <span>{{ tech }}</span>
                  }
                </div>
                <div class="card-modal__footer">
                  <app-liquid-button
                    [label]="i18n.t({ en: 'Open in deep-dive page', zh: '前往对应专题页' })"
                    [routerTo]="card.route"
                    variant="dark"
                    icon="arrow_forward"
                    (click)="selectedCard.set(null)"
                  />
                </div>
              </div>
            </div>
          </div>
        </div>
      }
    </div>
  `,
  styles: [`
    .home-carousel {
      position: relative;
      padding-top: 9rem;
      overflow-x: clip;
    }
    @media (width > 64rem) {
      .home-carousel { padding-top: 14rem; }
    }
    .home-carousel__about-container {
      max-width: min(108rem, calc(100% - 4.8rem));
      margin-inline: auto;
      margin-bottom: 5.2rem;
      display: flex;
      flex-direction: column;
      align-items: center;
      gap: 1.8rem;
      text-align: center;
    }
    .home-carousel__about-eyebrow {
      font-family: var(--gl-font-mono);
      font-size: 1.3rem;
      font-weight: 700;
      letter-spacing: 0.08em;
      text-transform: uppercase;
      color: var(--gl-color-ink-muted);
    }
    .home-carousel__about-subheading {
      font-family: var(--gl-font-sans);
      font-size: clamp(2.4rem, 4vw, 5rem);
      font-weight: 500;
      line-height: 1.14;
      letter-spacing: -0.02em;
      text-wrap: balance;
    }
    .home-carousel__title {
      text-align: center;
      font-family: var(--gl-font-sans);
      font-size: clamp(3.6rem, 6.8vw, 8.8rem);
      font-weight: 500;
      line-height: 1.06;
      letter-spacing: -0.025em;
      max-width: 84%;
      margin-inline: auto;
      margin-bottom: 5.6rem;
      text-wrap: balance;
    }

    .home-carousel__container {
      position: relative;
      isolation: isolate;
      z-index: 1;
      width: 100%;
      height: 50rem;
      padding-top: 1rem;
      cursor: grab;
      user-select: none;
      -webkit-user-select: none;
      touch-action: pan-y;
      outline: none;
    }
    .home-carousel__container.is-dragging { cursor: grabbing; }
    @media (width > 64rem) {
      .home-carousel__container { height: 61rem; }
    }
    .home-carousel__arc {
      position: relative;
      width: 100%;
      height: 100%;
    }
    .carousel-card {
      position: absolute;
      left: 50%;
      top: 1.6rem;
      width: 26rem;
      height: 43rem;
      margin-left: -13rem;
      border-radius: 2.6rem;
      background-color: #fff;
      color: #1A1A1A;
      border: 1px solid rgba(26, 26, 26, 0.08);
      display: flex;
      flex-direction: column;
      box-shadow: 0 2rem 5rem rgba(0, 0, 0, 0.08);
      transform-origin: center bottom;
      transition: box-shadow 0.3s ease;
      cursor: pointer;
    }
    @media (width > 64rem) {
      .carousel-card {
        width: 35.5rem;
        height: 54rem;
        margin-left: -17.75rem;
      }
    }
    .carousel-card.is-centered {
      box-shadow: 0 2.8rem 6.8rem rgba(0, 0, 0, 0.16);
    }
    .carousel-card--dark {
      background-color: #2A2A31;
      color: #F5F2EC;
      border-color: rgba(255, 255, 255, 0.15);
    }
    .carousel-card__image {
      margin: 1.4rem;
      height: 22rem;
      border-radius: 1.8rem;
      overflow: hidden;
      position: relative;
      background: #e9e4dd;
    }
    .carousel-card--dark .carousel-card__image {
      background: #17171a;
    }
    @media (width > 64rem) {
      .carousel-card__image {
        margin: 2rem;
        height: 30rem;
      }
    }
    .carousel-card__image img {
      width: 100%;
      height: 100%;
      object-fit: cover;
      object-position: top center;
      transition: transform 0.55s cubic-bezier(0.22, 1, 0.36, 1);
    }
    .carousel-card:hover .carousel-card__image img {
      transform: scale(1.04);
    }
    .carousel-card__badge {
      align-self: flex-start;
      padding: 0.35rem 0.95rem;
      border-radius: 999rem;
      background: #F1EDE6;
      color: #32302D;
      font-family: var(--gl-font-mono);
      font-size: 1.05rem;
      font-weight: 500;
      letter-spacing: 0.03em;
    }
    .carousel-card--dark .carousel-card__badge {
      background: rgba(255, 255, 255, 0.14);
      color: #F5F2EC;
    }
    .carousel-card__content {
      margin: 0 1.8rem 1.8rem;
      display: flex;
      flex: 1;
      flex-direction: column;
      gap: 0.8rem;
    }
    @media (width > 64rem) {
      .carousel-card__content { margin: 0 2.4rem 2.2rem; }
    }
    .carousel-card__content__title {
      font-family: var(--gl-font-sans);
      font-size: 2rem;
      font-weight: 500;
      line-height: 1.15;
    }
    @media (width > 64rem) {
      .carousel-card__content__title { font-size: 2.3rem; }
    }
    .carousel-card__content__subtitle {
      font-size: 1.35rem;
      line-height: 1.45;
      color: #4A4845;
      display: -webkit-box;
      -webkit-line-clamp: 3;
      -webkit-box-orient: vertical;
      overflow: hidden;
    }
    .carousel-card--dark .carousel-card__content__subtitle {
      color: #CCC8C0;
    }
    .carousel-card__actions { margin-top: auto; }
    .carousel-card__cta {
      display: inline-flex;
      align-items: center;
      gap: 0.4rem;
      background: none;
      border: none;
      padding: 0;
      color: inherit;
      font-size: 1.4rem;
      font-weight: 500;
      cursor: pointer;
    }
    .carousel-card__cta:hover { text-decoration: underline; }
    .carousel-card__cta__icon { font-size: 1.6rem; }

    .home-carousel__controls {
      display: flex;
      align-items: center;
      justify-content: center;
      gap: 1.4rem;
      margin-top: 2rem;
      margin-bottom: 4.2rem;
    }
    .home-carousel__button {
      width: 5.4rem;
      height: 5.4rem;
      border-radius: 999rem;
      border: 2px solid var(--gl-control-border);
      background: var(--gl-cat-bg-alt);
      color: var(--gl-color-ink);
      display: inline-flex;
      align-items: center;
      justify-content: center;
      cursor: pointer;
      transition: background-color 0.2s ease, transform 0.2s ease;
    }
    .home-carousel__button:hover:not(:disabled) {
      background: var(--gl-cat-accent-soft);
      transform: scale(1.05);
    }
    .home-carousel__button:disabled { opacity: 0.32; cursor: not-allowed; }
    .home-carousel__counter {
      font-family: var(--gl-font-mono);
      font-size: 1.3rem;
      min-width: 5.6rem;
      text-align: center;
      color: var(--gl-color-ink-muted);
    }

    .categories {
      padding-bottom: 8rem;
    }
    .categories__wrapper {
      display: flex;
      flex-wrap: wrap;
      justify-content: center;
      gap: 1rem 1.2rem;
      padding-inline: var(--gl-inset);
    }
    .categories__button {
      font-family: var(--gl-font-sans);
      font-weight: 500;
      font-size: 1.45rem;
      padding: 1.25rem 2.6rem;
      border-radius: 999rem;
      border: none;
      cursor: pointer;
      color: #1A1A1A;
      transition: transform 0.2s cubic-bezier(0.22, 1, 0.36, 1), background-color 0.25s ease, color 0.25s ease;
    }
    @media (width > 64rem) {
      .categories__button {
        font-size: 1.85rem;
        padding: 1.65rem 3.4rem;
      }
    }
    .categories__button:hover { transform: translateY(-2px); }
    .categories__button--all { background-color: #e8dfd5; }
    .categories__button--all.active { background-color: #ddd3c7; outline: 2px solid #1A1A1A; }
    .categories__button--create { background-color: #ffddfd; }
    .categories__button--create.active { background-color: #ffbdf9; outline: 2px solid #1A1A1A; }
    .categories__button--develop { background-color: #36373D; color: #F5F2EC; }
    .categories__button--develop.active { background-color: #48f08b; color: #0F1A14; }
    .categories__button--explore { background-color: #ffe28d; }
    .categories__button--explore.active { background-color: #fcc934; outline: 2px solid #1A1A1A; }
    .categories__button--learn { background-color: #ccdcff; color: #102447; }
    .categories__button--learn.active { background-color: #5e9bff; color: #0C1A33; outline: 2px solid #0C1A33; }

    /* Modal */
    .card-modal-backdrop {
      position: fixed;
      inset: 0;
      z-index: 1000;
      background: rgba(12, 12, 16, 0.72);
      backdrop-filter: blur(10px);
      display: grid;
      place-items: center;
      padding: 2rem;
    }
    .card-modal {
      position: relative;
      z-index: 1001;
      width: min(92rem, 100%);
      max-height: 90dvh;
      overflow-y: auto;
      border-radius: 2.8rem;
      background: #FFFFFF;
      color: #1A1A1A;
      padding: 2.8rem;
      box-shadow: 0 3.2rem 8rem rgba(0, 0, 0, 0.35);
    }
    .card-modal__close {
      position: absolute;
      top: 1.8rem;
      right: 1.8rem;
      width: 4.2rem;
      height: 4.2rem;
      border-radius: 50%;
      border: 1.5px solid rgba(26, 26, 26, 0.18);
      background: #F6F3EE;
      color: #1A1A1A;
      cursor: pointer;
      display: grid;
      place-items: center;
    }
    .card-modal__grid {
      display: grid;
      grid-template-columns: 1fr;
      gap: 2.8rem;
      align-items: center;
    }
    @media (width > 48rem) {
      .card-modal__grid { grid-template-columns: 0.85fr 1.25fr; }
    }
    .card-modal__media {
      border-radius: 2.2rem;
      overflow: hidden;
      background: #16161B;
      padding: 1.2rem;
      display: flex;
      justify-content: center;
      align-items: center;
    }
    .card-modal__media img {
      display: block;
      width: auto;
      max-width: 100%;
      max-height: 48rem;
      border-radius: 1.6rem;
      object-fit: contain;
    }
    .card-modal__body {
      display: flex;
      flex-direction: column;
      align-items: flex-start;
      gap: 1.6rem;
    }
    .card-modal__body h3 {
      font-family: var(--gl-font-sans);
      font-size: 3rem;
      font-weight: 500;
      line-height: 1.1;
      color: #1A1A1A;
    }
    .card-modal .gl-pill-badge {
      background: #EFECE6;
      color: #1A1A1A;
      border-color: rgba(26, 26, 26, 0.14);
    }
    .card-modal__summary { font-size: 1.6rem; color: #4A4845; }
    .card-modal__list {
      display: flex;
      flex-direction: column;
      gap: 1rem;
      color: #1A1A1A;
    }
    .card-modal__list li {
      display: flex;
      align-items: flex-start;
      gap: 0.9rem;
      font-size: 1.45rem;
    }
    .card-modal__list .material-symbols-outlined { font-size: 1.9rem; color: #128739; margin-top: 0.2rem; }
    .card-modal__chips {
      display: flex;
      flex-wrap: wrap;
      gap: 0.8rem;
    }
    .card-modal__chips span {
      font-family: var(--gl-font-mono);
      font-size: 1.2rem;
      padding: 0.5rem 1.1rem;
      border-radius: 999rem;
      background: #EFECE6;
      color: #1A1A1A;
    }
    .card-modal__footer { margin-top: 0.8rem; }
  `],
})
export class OrbitalCarouselComponent implements OnDestroy {
  readonly i18n = inject(I18nService);
  readonly Math = Math;
  readonly categories = CATEGORIES;

  readonly visibleCards = computed(() => {
    const cat = this.i18n.category();
    return cat === 'all'
      ? EXPERIMENT_CARDS
      : EXPERIMENT_CARDS.filter((c) => c.category === cat);
  });

  readonly activeCategoryMeta = computed(
    () => CATEGORIES.find((c) => c.key === this.i18n.category()) ?? CATEGORIES[0]
  );

  readonly virtualPos = signal(0);
  readonly activeCardIndex = computed(() =>
    Math.max(0, Math.min(this.visibleCards().length - 1, Math.round(this.virtualPos())))
  );
  readonly dragging = signal(false);
  readonly selectedCard = signal<ExperimentCard | null>(null);

  private dragStartX = 0;
  private dragStartPos = 0;
  private dragDistance = 0;
  private targetPos = 0;
  private animId = 0;

  constructor() {
    effect(() => {
      // Reset orbital index smoothly whenever category changes
      this.visibleCards();
      this.animateTo(0);
    });
  }

  ngOnDestroy(): void {
    if (this.animId) cancelAnimationFrame(this.animId);
  }

  selectCategory(cat: LabsCategory): void {
    this.i18n.setCategory(cat);
  }

  step(delta: number): void {
    const max = this.visibleCards().length - 1;
    const next = Math.max(0, Math.min(max, this.activeCardIndex() + delta));
    this.animateTo(next);
  }

  onCardClick(idx: number, card: ExperimentCard): void {
    if (this.dragDistance > 8) return;
    if (idx === this.activeCardIndex()) {
      this.selectedCard.set(card);
    } else {
      this.animateTo(idx);
    }
  }

  cardTransform(idx: number): string {
    const offset = idx - this.virtualPos();
    const isDesktop = typeof window !== 'undefined' && window.innerWidth > 1024;
    const radius = isDesktop ? 3400 : 1400;
    const angleStep = isDesktop ? 0.118 : 0.215;
    const theta = offset * angleStep;
    const x = radius * Math.sin(theta);
    const y = radius * (1 - Math.cos(theta));
    const scale = Math.max(0.86, 1 - Math.abs(offset) * 0.04);
    return `translate3d(${x.toFixed(1)}px, ${y.toFixed(1)}px, 0) rotate(${theta.toFixed(4)}rad) scale(${scale.toFixed(3)})`;
  }

  cardOpacity(idx: number): number {
    const dist = Math.abs(idx - this.virtualPos());
    return dist > 3.5 ? 0 : Math.max(0.42, 1 - dist * 0.18);
  }

  onPointerDown(event: PointerEvent): void {
    if ((event.target as HTMLElement).closest('button')) return;
    this.dragging.set(true);
    this.dragStartX = event.clientX;
    this.dragStartPos = this.virtualPos();
    this.dragDistance = 0;
    if (this.animId) cancelAnimationFrame(this.animId);
  }

  @HostListener('window:pointermove', ['$event'])
  onPointerMove(event: PointerEvent): void {
    if (!this.dragging()) return;
    const dx = event.clientX - this.dragStartX;
    this.dragDistance = Math.abs(dx);
    const pxPerCard = typeof window !== 'undefined' && window.innerWidth > 1024 ? 320 : 220;
    const max = Math.max(0, this.visibleCards().length - 1);
    const raw = this.dragStartPos - dx / pxPerCard;
    // Rubber-band clamp at edges
    const clamped = raw < 0 ? raw * 0.3 : raw > max ? max + (raw - max) * 0.3 : raw;
    this.virtualPos.set(clamped);
  }

  @HostListener('window:pointerup')
  onPointerUp(): void {
    if (!this.dragging()) return;
    this.dragging.set(false);
    const max = Math.max(0, this.visibleCards().length - 1);
    const snapped = Math.max(0, Math.min(max, Math.round(this.virtualPos())));
    this.animateTo(snapped);
  }

  @HostListener('window:keydown.escape')
  onEscape(): void {
    this.selectedCard.set(null);
  }

  private animateTo(target: number): void {
    this.targetPos = target;
    if (this.animId) cancelAnimationFrame(this.animId);
    const loop = () => {
      const cur = this.virtualPos();
      const diff = this.targetPos - cur;
      if (Math.abs(diff) < 0.004) {
        this.virtualPos.set(this.targetPos);
        return;
      }
      this.virtualPos.set(cur + diff * 0.16);
      this.animId = requestAnimationFrame(loop);
    };
    this.animId = requestAnimationFrame(loop);
  }
}
