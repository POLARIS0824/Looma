import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { I18nService } from '../../core/i18n.service';
import { RELEASES_URL } from '../../core/looma-data';
import { FallingElementsComponent } from '../../shared/falling-elements.component';
import { FooterComponent } from '../../shared/footer.component';
import { HeaderComponent } from '../../shared/header.component';
import { LiquidButtonComponent } from '../../shared/liquid-button.component';
import { ShapesBgComponent } from '../../shared/shapes-bg.component';
import { FeaturedHeroComponent } from './featured-hero.component';
import { GraduationCarouselComponent } from './graduation-carousel.component';
import { OrbitalCarouselComponent } from './orbital-carousel.component';

@Component({
  selector: 'app-home-page',
  standalone: true,
  imports: [
    HeaderComponent,
    FeaturedHeroComponent,
    ShapesBgComponent,
    OrbitalCarouselComponent,
    GraduationCarouselComponent,
    LiquidButtonComponent,
    FallingElementsComponent,
    FooterComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div [class]="'gl-page-shell gl-cat-' + i18n.category()">
      <app-header [heroActive]="true" [darkBg]="i18n.category() === 'develop'" />

      <main>
        <div class="hero-container">
          <app-featured-hero />
        </div>

        <div class="home-flow">
          <app-shapes-bg [category]="i18n.category()" />

          <app-orbital-carousel />

          <app-graduation-carousel />

          <!-- Pre-footer CTA + Matter.js Interactive Physics Shapes -->
          <section id="stay-connected" class="pre-footer">
            <div class="pre-footer__inner">
              <h2 class="pre-footer__title gl-difference-ink">
                {{ i18n.t({
                  en: 'Own your notes. Run AI on your phone.',
                  zh: '笔记归你所有，AI 在手机端运行。'
                }) }}
              </h2>

              <div class="pre-footer__actions">
                <app-liquid-button
                  [label]="i18n.t({ en: 'Launch Playground', zh: '体验交互实验室' })"
                  routerTo="/playground"
                  variant="soft"
                  icon="science"
                />
                <app-liquid-button
                  [label]="i18n.t({ en: 'Get v0.4.0 APK', zh: '下载 v0.4.0 APK' })"
                  [href]="releasesUrl"
                  variant="soft"
                  icon="download"
                />
              </div>
            </div>

            <div class="pre-footer-shapes">
              <div class="pre-footer-shapes__inner">
                <app-falling-elements />
              </div>
            </div>
          </section>
        </div>
      </main>

      <app-footer />
    </div>
  `,
  styles: [`
    .home-flow {
      position: relative;
    }
    .pre-footer {
      position: relative;
      padding-inline: var(--gl-inset);
      overflow-x: clip;
    }
    .pre-footer__inner {
      max-width: var(--gl-content-max-width);
      margin-inline: auto;
      padding-top: 8rem;
      display: flex;
      flex-direction: column;
      align-items: center;
      text-align: center;
    }
    @media (width > 64rem) {
      .pre-footer__inner { padding-top: 14rem; }
    }
    .pre-footer__title {
      max-width: 84rem;
      font-family: var(--gl-font-sans);
      font-size: clamp(3.2rem, 5.4vw, 6rem);
      font-weight: 500;
      line-height: 1.1;
      letter-spacing: -0.02em;
      text-wrap: balance;
    }
    .pre-footer__actions {
      display: flex;
      flex-wrap: wrap;
      justify-content: center;
      gap: 1.4rem;
      margin-top: 4rem;
    }
    .pre-footer-shapes {
      position: relative;
      margin-top: 2.4rem;
    }
    .pre-footer-shapes__inner {
      position: relative;
      max-width: var(--gl-content-max-width);
      margin-inline: auto;
    }
    .pre-footer-shapes__inner::after {
      content: "";
      position: absolute;
      bottom: 0;
      left: 0;
      right: 0;
      height: 1px;
      background: var(--gl-color-ink);
      opacity: 0.28;
      z-index: 2;
    }
  `],
})
export class HomePageComponent {
  readonly i18n = inject(I18nService);
  readonly releasesUrl = RELEASES_URL;
}
