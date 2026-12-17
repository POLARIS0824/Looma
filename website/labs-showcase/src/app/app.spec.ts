import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { I18nService } from './core/i18n.service';
import { EXPERIMENT_CARDS } from './core/looma-data';
import { OrbitalCarouselComponent } from './pages/home/orbital-carousel.component';
import { PlaygroundPageComponent } from './pages/playground/playground-page.component';
import { App } from './app';
import { routes } from './app.routes';

describe('Looma Website', () => {
  beforeEach(async () => {
    localStorage.clear();
    await TestBed.configureTestingModule({
      imports: [App, PlaygroundPageComponent, OrbitalCarouselComponent],
      providers: [provideRouter(routes)],
    }).compileComponents();
  });

  it('should create the root app', () => {
    const fixture = TestBed.createComponent(App);
    expect(fixture.componentInstance).toBeTruthy();
  });

  it('defaults to English and toggles cleanly to Simplified Chinese', () => {
    const i18n = TestBed.inject(I18nService);
    expect(i18n.lang()).toBe('en');
    expect(i18n.t({ en: 'Looma', zh: '织网' })).toBe('Looma');

    i18n.toggleLang();
    expect(i18n.lang()).toBe('zh');
    expect(i18n.t({ en: 'Looma', zh: '织网' })).toBe('织网');
  });

  it('matches Cold brew semantically when keyword search returns zero results', () => {
    const fixture = TestBed.createComponent(PlaygroundPageComponent);
    const pg = fixture.componentInstance;

    pg.query.set('drink to make at home');
    pg.semanticEnabled.set(false);
    expect(pg.searchResults().length).toBe(0);

    pg.semanticEnabled.set(true);
    const results = pg.searchResults();
    expect(results.length).toBeGreaterThan(0);
    expect(results[0].note.id).toBe('cold-brew');
  });

  it('opens and closes the orbital card detail modal cleanly', () => {
    const fixture = TestBed.createComponent(OrbitalCarouselComponent);
    const comp = fixture.componentInstance;
    comp.selectedCard.set(EXPERIMENT_CARDS[0]);
    fixture.detectChanges();

    const modal = (fixture.nativeElement as HTMLElement).querySelector('.card-modal');
    expect(modal).toBeTruthy();
    expect(modal?.textContent).toContain('Vault Home & Folders');

    const closeBtn = modal?.querySelector('.card-modal__close') as HTMLButtonElement | null;
    closeBtn?.click();
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).querySelector('.card-modal')).toBeNull();
  });
});
