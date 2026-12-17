import { Injectable, computed, effect, inject, signal } from '@angular/core';
import { DOCUMENT } from '@angular/common';

export type Lang = 'en' | 'zh';
export type LabsCategory = 'all' | 'create' | 'develop' | 'explore' | 'learn';

export interface BiText {
  en: string;
  zh: string;
}

const STORAGE_KEY = 'looma-website-lang';

@Injectable({ providedIn: 'root' })
export class I18nService {
  private readonly doc = inject(DOCUMENT);

  readonly lang = signal<Lang>(this.readInitialLang());
  readonly category = signal<LabsCategory>('all');
  readonly isZh = computed(() => this.lang() === 'zh');

  constructor() {
    effect(() => {
      const current = this.lang();
      this.doc.documentElement.lang = current === 'zh' ? 'zh-CN' : 'en';
      try {
        localStorage.setItem(STORAGE_KEY, current);
      } catch {
        // Ignore storage errors in restricted contexts
      }
    });
  }

  t(text: BiText): string {
    return this.lang() === 'zh' ? text.zh : text.en;
  }

  setLang(next: Lang): void {
    this.lang.set(next);
  }

  toggleLang(): void {
    this.lang.update((prev) => (prev === 'en' ? 'zh' : 'en'));
  }

  setCategory(next: LabsCategory): void {
    this.category.set(next);
  }

  private readInitialLang(): Lang {
    try {
      const saved = localStorage.getItem(STORAGE_KEY);
      if (saved === 'en' || saved === 'zh') {
        return saved;
      }
    } catch {
      // Ignore storage access errors
    }
    return 'en';
  }
}
