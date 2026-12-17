import { ChangeDetectionStrategy, Component, HostListener, computed, inject, input, signal } from '@angular/core';
import { RouterLink, RouterLinkActive } from '@angular/router';
import { I18nService } from '../core/i18n.service';
import { GITHUB_URL } from '../core/looma-data';
import { ShapeComponent } from './shape.component';

@Component({
  selector: 'app-header',
  standalone: true,
  imports: [RouterLink, RouterLinkActive, ShapeComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <header
      class="header"
      [class.surface--dark]="surfaceMode() === 'dark'"
      [class.surface--light]="surfaceMode() === 'light'"
      [class.is-scrolled]="scrolledPastTop()"
      [attr.data-can-hide]="canHide() && !menuOpen()"
      [attr.data-open]="menuOpen()"
    >
      <nav aria-label="Main navigation" class="container" [class.container--open]="menuOpen()">
        <div aria-hidden="true" class="header__blur">
          <span class="header__blur-layer header__blur-layer--1"></span>
          <span class="header__blur-layer header__blur-layer--2"></span>
          <span class="header__blur-layer header__blur-layer--3"></span>
          <span class="header__blur-layer header__blur-layer--4"></span>
          <span class="header__blur-layer header__blur-layer--5"></span>
        </div>

        <div class="header__brand">
          <a routerLink="/" class="header__title" (click)="closeMenu()" [attr.aria-label]="'Looma Home'">
            <svg class="header__mark" viewBox="18 18 72 72" aria-hidden="true">
              <rect x="18" y="18" width="72" height="72" rx="20" fill="#FFFFFF" stroke="#DADCE0" stroke-width="0.8"/>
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
            <span class="header__wordmark">Looma</span>
          </a>
        </div>

        <ul class="header__links">
          <li>
            <a routerLink="/" routerLinkActive="is-active" [routerLinkActiveOptions]="{ exact: true }">
              {{ i18n.t({ en: 'Showcase', zh: '概览' }) }}
            </a>
          </li>
          <li>
            <a routerLink="/playground" routerLinkActive="is-active">
              {{ i18n.t({ en: 'Playground', zh: '交互实验室' }) }}
            </a>
          </li>
          <li>
            <a routerLink="/architecture" routerLinkActive="is-active">
              {{ i18n.t({ en: 'Architecture', zh: '架构与文档' }) }}
            </a>
          </li>
          <li>
            <a routerLink="/releases" routerLinkActive="is-active">
              {{ i18n.t({ en: 'Releases', zh: '版本与构建' }) }}
            </a>
          </li>
        </ul>

        <div class="header__actions">
          <button
            type="button"
            class="header__lang-btn"
            (click)="i18n.toggleLang()"
            [attr.aria-label]="i18n.isZh() ? 'Switch language to English' : '切换为简体中文'"
          >
            <span [class.is-on]="!i18n.isZh()">EN</span>
            <span class="header__lang-sep">/</span>
            <span [class.is-on]="i18n.isZh()">中文</span>
          </button>

          <ul class="header__socials">
            <li>
              <a [href]="githubUrl" target="_blank" rel="noopener noreferrer" aria-label="Looma GitHub Repository">
                <svg viewBox="0 0 24 24" fill="currentColor" aria-hidden="true">
                  <path d="M12 2C6.477 2 2 6.484 2 12.017c0 4.425 2.865 8.18 6.839 9.504.5.092.682-.217.682-.483 0-.237-.008-.868-.013-1.703-2.782.605-3.369-1.343-3.369-1.343-.454-1.158-1.11-1.466-1.11-1.466-.908-.62.069-.608.069-.608 1.003.07 1.53 1.032 1.53 1.032.892 1.53 2.341 1.088 2.91.832.092-.647.35-1.088.636-1.338-2.22-.253-4.555-1.113-4.555-4.951 0-1.093.39-1.988 1.029-2.688-.103-.253-.446-1.272.098-2.65 0 0 .84-.27 2.75 1.026A9.564 9.564 0 0112 6.844c.85.004 1.705.115 2.504.337 1.909-1.296 2.747-1.027 2.747-1.027.546 1.379.202 2.398.1 2.651.64.7 1.028 1.595 1.028 2.688 0 3.848-2.339 4.695-4.566 4.943.359.309.678.92.678 1.855 0 1.338-.012 2.419-.012 2.747 0 .268.18.58.688.482A10.019 10.019 0 0022 12.017C22 6.484 17.522 2 12 2z"/>
                </svg>
              </a>
            </li>
          </ul>

          <button
            type="button"
            class="header__mobile-button"
            (click)="toggleMenu()"
            [attr.aria-expanded]="menuOpen()"
            [attr.aria-label]="menuOpen() ? 'Close menu' : 'Open menu'"
          >
            <span class="material-symbols-outlined header__mobile-icon header__mobile-icon--open">menu</span>
            <span class="material-symbols-outlined header__mobile-icon header__mobile-icon--close">close</span>
          </button>
        </div>
      </nav>

      <nav aria-label="Mobile navigation" class="header__mobile-menu" [attr.aria-hidden]="!menuOpen()">
        <div aria-hidden="true" class="header__shapes gl-float">
          <app-shape name="hexagon" class="header__shape header__shape--hexagon" />
          <app-shape name="circle" class="header__shape header__shape--circle" />
          <app-shape name="square" class="header__shape header__shape--square" />
        </div>
        <ul>
          <li><a routerLink="/" (click)="closeMenu()">{{ i18n.t({ en: 'Showcase', zh: '概览' }) }}</a></li>
          <li><a routerLink="/playground" (click)="closeMenu()">{{ i18n.t({ en: 'Playground', zh: '交互实验室' }) }}</a></li>
          <li><a routerLink="/architecture" (click)="closeMenu()">{{ i18n.t({ en: 'Architecture', zh: '架构与文档' }) }}</a></li>
          <li><a routerLink="/releases" (click)="closeMenu()">{{ i18n.t({ en: 'Releases', zh: '版本与构建' }) }}</a></li>
        </ul>
      </nav>
    </header>
  `,
  styles: [`
    .header {
      background-color: transparent;
      position: relative;
      z-index: 30;
    }
    .header .container {
      position: fixed;
      top: 0;
      left: 0;
      right: 0;
      z-index: 25;
      min-height: var(--nav-height);
      padding: var(--nav-padding-block) var(--nav-padding-inline);
      display: flex;
      align-items: center;
      justify-content: space-between;
      transition: transform 0.3s ease-in-out, color 0.3s ease, background-color 0.3s ease;
    }
    @media (width > 1024px) {
      .header .container {
        display: grid;
        grid-template-columns: 1fr auto 1fr;
        gap: 1.2rem;
      }
    }
    .header[data-can-hide="true"] .container {
      transform: translateY(-140%);
    }
    .header__blur {
      position: absolute;
      inset: 0;
      z-index: 0;
      height: calc(var(--nav-height) + 1.4rem);
      pointer-events: none;
    }
    .header__blur-layer {
      position: absolute;
      inset: 0;
      background: transparent;
      backdrop-filter: blur(var(--blur));
      -webkit-backdrop-filter: blur(var(--blur));
      mask-repeat: no-repeat;
      mask-size: 100% 100%;
      -webkit-mask-repeat: no-repeat;
      -webkit-mask-size: 100% 100%;
    }
    .header__blur-layer--1 { --blur: 4px; -webkit-mask-image: linear-gradient(to bottom, transparent 0%, transparent 40%, #000 60%, #000 80%, transparent 100%); mask-image: linear-gradient(to bottom, transparent 0%, transparent 40%, #000 60%, #000 80%, transparent 100%); }
    .header__blur-layer--2 { --blur: 6px; -webkit-mask-image: linear-gradient(to bottom, transparent 0%, transparent 20%, #000 40%, #000 60%, transparent 80%, transparent 100%); mask-image: linear-gradient(to bottom, transparent 0%, transparent 20%, #000 40%, #000 60%, transparent 80%, transparent 100%); }
    .header__blur-layer--3 { --blur: 10px; -webkit-mask-image: linear-gradient(to bottom, transparent 0%, #000 20%, #000 40%, transparent 60%, transparent 100%); mask-image: linear-gradient(to bottom, transparent 0%, #000 20%, #000 40%, transparent 60%, transparent 100%); }
    .header__blur-layer--4 { --blur: 18px; -webkit-mask-image: linear-gradient(to bottom, #000 0%, #000 20%, transparent 40%, transparent 100%); mask-image: linear-gradient(to bottom, #000 0%, #000 20%, transparent 40%, transparent 100%); }
    .header__blur-layer--5 { --blur: 32px; -webkit-mask-image: linear-gradient(to bottom, #000 0%, transparent 20%, transparent 100%); mask-image: linear-gradient(to bottom, #000 0%, transparent 20%, transparent 100%); }

    /* Explicit high-contrast surface modes (no muddy difference inversion) */
    .header.surface--dark {
      --icon-border: rgba(245, 242, 236, 0.3);
      --icon-hover-bg: rgba(245, 242, 236, 0.14);
    }
    .header.surface--dark[data-open="false"] .container {
      color: #F5F2EC;
    }
    .header.surface--dark.is-scrolled[data-open="false"] .container {
      background: linear-gradient(to bottom, rgba(16, 16, 20, 0.84) 0%, rgba(16, 16, 20, 0.56) 75%, transparent 100%);
    }
    .header.surface--light {
      --icon-border: rgba(26, 26, 26, 0.24);
      --icon-hover-bg: rgba(26, 26, 26, 0.08);
    }
    .header.surface--light[data-open="false"] .container {
      color: #1A1A1A;
    }
    .header.surface--light.is-scrolled[data-open="false"] .container {
      background: linear-gradient(to bottom, rgba(243, 239, 234, 0.88) 0%, rgba(243, 239, 234, 0.62) 75%, transparent 100%);
    }
    .header[data-open="true"] .container {
      color: #fff;
      background: transparent;
    }

    .header__brand, .header__links, .header__actions {
      position: relative;
      z-index: 2;
    }
    .header__title {
      display: inline-flex;
      align-items: center;
      gap: 1rem;
    }
    .header__mark {
      width: 3.4rem;
      height: 3.4rem;
      flex-shrink: 0;
    }
    .header__wordmark {
      font-family: var(--gl-font-sans);
      font-size: 2.1rem;
      font-weight: 500;
      letter-spacing: -0.02em;
    }
    .header__links {
      display: none;
      gap: 2.8rem;
      font-family: var(--gl-font-sans);
      font-size: 1.7rem;
      font-weight: 500;
      justify-self: center;
    }
    @media (width > 1024px) {
      .header__links { display: flex; }
    }
    .header__links a {
      opacity: 0.72;
      transition: opacity 0.2s ease;
    }
    .header__links a:hover,
    .header__links a.is-active {
      opacity: 1;
      text-decoration: underline;
      text-underline-offset: 0.6rem;
      text-decoration-thickness: 2px;
    }
    .header__actions {
      display: flex;
      align-items: center;
      justify-self: end;
      gap: 0.8rem;
    }
    .header__lang-btn {
      display: inline-flex;
      align-items: center;
      gap: 0.4rem;
      height: 3.8rem;
      padding: 0 1.4rem;
      border-radius: 999rem;
      border: 1.5px solid var(--icon-border);
      background: transparent;
      color: inherit;
      font-family: var(--gl-font-mono);
      font-size: 1.2rem;
      font-weight: 500;
      cursor: pointer;
      backdrop-filter: blur(8px);
      transition: background-color 0.25s ease, border-color 0.25s ease;
    }
    .header__lang-btn:hover { background-color: var(--icon-hover-bg); }
    .header__lang-btn span { opacity: 0.62; }
    .header__lang-btn span.is-on { opacity: 1; font-weight: 700; }
    .header__lang-sep { opacity: 0.38 !important; }

    .header__socials { display: none; }
    @media (width > 64rem) {
      .header__socials { display: flex; align-items: center; }
    }
    .header__socials a {
      display: flex;
      align-items: center;
      justify-content: center;
      width: 3.8rem;
      height: 3.8rem;
      border-radius: 50%;
      border: 1.5px solid var(--icon-border);
      transition: background-color 0.25s ease, transform 0.2s ease;
    }
    .header__socials a:hover {
      background-color: var(--icon-hover-bg);
      transform: scale(1.06);
    }
    .header__socials svg { width: 1.8rem; height: 1.8rem; }

    .header__mobile-button {
      display: grid;
      place-items: center;
      width: 3.8rem;
      height: 3.8rem;
      border: 1.5px solid var(--icon-border);
      border-radius: 50%;
      background: transparent;
      color: inherit;
      cursor: pointer;
    }
    @media (width > 1024px) {
      .header__mobile-button { display: none; }
    }
    .header__mobile-icon {
      grid-area: 1 / 1;
      font-size: 2rem;
      transition: opacity 0.2s ease, transform 0.2s ease;
    }
    .header__mobile-icon--close { opacity: 0; transform: rotate(-90deg); }
    .header[data-open="true"] .header__mobile-icon--open { opacity: 0; transform: rotate(90deg); }
    .header[data-open="true"] .header__mobile-icon--close { opacity: 1; transform: rotate(0); }

    .header__mobile-menu {
      position: fixed;
      inset: 0;
      display: flex;
      flex-direction: column;
      padding: calc(var(--nav-height) + 2rem) 2.4rem 4rem;
      background-color: #0d0d10;
      color: #fff;
      visibility: hidden;
      opacity: 0;
      pointer-events: none;
      overflow: hidden;
      z-index: 20;
      transition: opacity 0.28s ease, visibility 0.28s ease;
    }
    .header[data-open="true"] .header__mobile-menu {
      visibility: visible;
      opacity: 1;
      pointer-events: auto;
    }
    .header__mobile-menu ul {
      position: relative;
      z-index: 2;
      flex: 1;
      display: flex;
      flex-direction: column;
      justify-content: center;
      gap: 3rem;
      font-family: var(--gl-font-sans);
      font-size: clamp(3.2rem, 8vw, 5.4rem);
      font-weight: 400;
      line-height: 1.1;
    }
    .header__shapes {
      position: absolute;
      inset: 0;
      pointer-events: none;
      opacity: 0.16;
    }
    .header__shapes .shape {
      position: absolute;
      width: 22rem;
      color: #fff;
    }
    .header__shapes ::ng-deep .shape--hexagon { top: 18%; left: 10%; }
    .header__shapes ::ng-deep .shape--circle { top: 46%; right: 4%; }
    .header__shapes ::ng-deep .shape--square { bottom: 8%; left: 22%; }
  `],
})
export class HeaderComponent {
  readonly i18n = inject(I18nService);
  readonly heroActive = input<boolean>(false);
  readonly darkBg = input<boolean>(false);
  readonly githubUrl = GITHUB_URL;

  readonly menuOpen = signal(false);
  readonly scrollY = signal(0);
  readonly canHide = signal(false);

  readonly scrolledPastTop = computed(() => this.scrollY() > 40);

  readonly surfaceMode = computed<'dark' | 'light'>(() => {
    if (this.heroActive() && typeof window !== 'undefined' && this.scrollY() < Math.max(460, window.innerHeight - 90)) {
      return 'dark';
    }
    return this.darkBg() ? 'dark' : 'light';
  });

  private lastY = 0;

  @HostListener('window:scroll')
  onScroll(): void {
    const y = window.scrollY || 0;
    this.scrollY.set(y);
    if (y > 140 && y - this.lastY > 8) {
      this.canHide.set(true);
    } else if (this.lastY - y > 6 || y <= 80) {
      this.canHide.set(false);
    }
    this.lastY = y;
  }

  toggleMenu(): void {
    this.menuOpen.update((open) => !open);
  }

  closeMenu(): void {
    this.menuOpen.set(false);
  }
}
