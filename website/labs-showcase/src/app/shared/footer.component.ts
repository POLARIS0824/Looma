import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import { I18nService } from '../core/i18n.service';
import { GITHUB_URL, RELEASES_URL } from '../core/looma-data';

@Component({
  selector: 'app-footer',
  standalone: true,
  imports: [RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <footer class="app-footer">
      <div class="app-footer__inner">
        <div class="app-footer__main">
          <nav aria-label="Footer" class="app-footer__links">
            <div class="app-footer__links__section">
              <h2 class="app-footer__links__section__title">
                {{ i18n.t({ en: 'Explore Looma Labs', zh: '探索 Looma 实验室' }) }}
              </h2>
              <ul>
                <li><a routerLink="/">{{ i18n.t({ en: 'Showcase', zh: '实验画廊' }) }}</a></li>
                <li><a routerLink="/playground">{{ i18n.t({ en: 'Interactive Playground', zh: '交互实验室' }) }}</a></li>
                <li><a routerLink="/architecture">{{ i18n.t({ en: 'Architecture & FAQ', zh: '架构与常见问题' }) }}</a></li>
                <li><a routerLink="/releases">{{ i18n.t({ en: 'v0.4.0 & Source Build', zh: 'v0.4.0 与源码构建' }) }}</a></li>
              </ul>
            </div>

            <div class="app-footer__links__section">
              <h2 class="app-footer__links__section__title">
                {{ i18n.t({ en: 'Open Source', zh: '开源生态' }) }}
              </h2>
              <ul>
                <li><a [href]="githubUrl" target="_blank" rel="noopener noreferrer">GitHub</a></li>
                <li><a [href]="releasesUrl" target="_blank" rel="noopener noreferrer">{{ i18n.t({ en: 'APK Releases', zh: 'APK 下载' }) }}</a></li>
                <li><a [href]="githubUrl + '/blob/main/docs/getting-started.md'" target="_blank" rel="noopener noreferrer">{{ i18n.t({ en: 'Getting Started', zh: '十分钟教程' }) }}</a></li>
                <li><a [href]="githubUrl + '/blob/main/LICENSE'" target="_blank" rel="noopener noreferrer">GPL-3.0</a></li>
              </ul>
            </div>
          </nav>
        </div>

        <div class="app-footer__wordmark" aria-label="Looma">
          <div class="app-footer__wordmark-inner">
            <svg class="app-footer__wordmark-mark" viewBox="18 18 72 72" aria-hidden="true">
              <rect x="18" y="18" width="72" height="72" rx="20" fill="#FFFFFF" stroke="#DADCE0" stroke-width="0.6"/>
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
            <span class="app-footer__wordmark-text">Looma Notes</span>
          </div>
        </div>

        <ul class="app-footer__socket">
          <li>LOOMA v0.4.0</li>
          <li>ANDROID 9.0+ · ARM64</li>
          <li>EMBEDDINGGEMMA 2 · CPU</li>
          <li>MATERIAL 3 EXPRESSIVE</li>
          <li>
            <button type="button" (click)="i18n.toggleLang()">
              {{ i18n.isZh() ? 'SWITCH TO ENGLISH' : '切换简体中文' }}
            </button>
          </li>
        </ul>
      </div>
    </footer>
  `,
  styles: [`
    .app-footer {
      position: relative;
      z-index: 2;
      font-family: var(--gl-font-text);
      color: var(--gl-color-ink);
      padding-inline: var(--gl-inset);
      padding-top: 4rem;
      overflow-x: clip;
    }
    .app-footer__inner {
      max-width: var(--gl-content-max-width);
      margin-inline: auto;
    }
    .app-footer__links {
      display: grid;
      grid-template-columns: 1fr;
      gap: 3rem;
      width: 100%;
    }
    @media (width > 48rem) {
      .app-footer__links {
        grid-template-columns: 1fr 1fr;
        gap: 4.8rem;
      }
    }
    .app-footer__links__section {
      display: flex;
      flex-direction: column;
      gap: 1.4rem;
      font-family: var(--gl-font-sans);
      font-size: 1.6rem;
    }
    .app-footer__links__section__title {
      margin: 0;
      font: inherit;
      font-weight: 500;
      color: var(--gl-color-ink);
    }
    .app-footer__links__section ul {
      display: flex;
      flex-wrap: wrap;
      gap: 1.2rem 3.2rem;
    }
    .app-footer__links__section a {
      color: var(--gl-color-ink-muted);
      transition: color var(--gl-transition-base);
    }
    .app-footer__links__section a:hover { color: var(--gl-color-ink); }

    .app-footer__wordmark {
      width: 100%;
      margin-top: 4.8rem;
      padding-bottom: 2.4rem;
      border-bottom: 1px solid var(--gl-control-border);
      color: var(--gl-color-ink);
    }
    .app-footer__wordmark-inner {
      display: flex;
      align-items: center;
      gap: clamp(1.4rem, 3vw, 3.6rem);
    }
    .app-footer__wordmark-mark {
      width: clamp(4.8rem, 8.5vw, 13rem);
      height: auto;
      flex-shrink: 0;
    }
    .app-footer__wordmark-text {
      font-family: var(--gl-font-sans);
      font-size: clamp(4.2rem, 10.5vw, 15.5rem);
      font-weight: 500;
      line-height: 0.94;
      letter-spacing: -0.04em;
    }
    .app-footer__socket {
      list-style: none;
      padding-block: 2.4rem 3.6rem;
      display: flex;
      flex-wrap: wrap;
      justify-content: space-between;
      align-items: center;
      gap: 1.4rem 3.2rem;
    }
    .app-footer__socket li {
      font-family: var(--gl-font-mono);
      font-size: 1.2rem;
      letter-spacing: 0.05em;
      text-transform: uppercase;
      color: var(--gl-color-ink-muted);
    }
    .app-footer__socket button {
      background: none;
      border: 1.5px solid var(--gl-control-border);
      border-radius: 999rem;
      padding: 0.6rem 1.4rem;
      font: inherit;
      letter-spacing: inherit;
      text-transform: inherit;
      color: var(--gl-color-ink);
      cursor: pointer;
      transition: background-color 0.2s ease, border-color 0.2s ease;
    }
    .app-footer__socket button:hover { background-color: var(--gl-color-border); }
  `],
})
export class FooterComponent {
  readonly i18n = inject(I18nService);
  readonly githubUrl = GITHUB_URL;
  readonly releasesUrl = RELEASES_URL;
}
