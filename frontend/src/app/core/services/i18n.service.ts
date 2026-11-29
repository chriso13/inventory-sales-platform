import { HttpClient } from '@angular/common/http';
import { Injectable, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';

export type Lang = 'en' | 'fr';
const KEY = 'isp.lang';

/** Small translation service: JSON files in /i18n, keys like "products.title", {{name}} placeholders. */
@Injectable({ providedIn: 'root' })
export class I18nService {
  private readonly http = inject(HttpClient);
  private readonly dict: Record<Lang, Record<string, string>> = { en: {}, fr: {} };

  readonly lang = signal<Lang>('en');

  async init(): Promise<void> {
    let saved: string | null = null;
    try { saved = localStorage.getItem(KEY); } catch { /* ignore */ }
    const browser = (navigator.language || 'en').slice(0, 2);
    const lang: Lang = saved === 'fr' || saved === 'en' ? saved : browser === 'fr' ? 'fr' : 'en';
    await this.use(lang);
  }

  async use(lang: Lang): Promise<void> {
    if (Object.keys(this.dict[lang]).length === 0) {
      this.dict[lang] = await firstValueFrom(this.http.get<Record<string, string>>(`i18n/${lang}.json`));
    }
    if (lang !== 'en' && Object.keys(this.dict.en).length === 0) {
      this.dict.en = await firstValueFrom(this.http.get<Record<string, string>>('i18n/en.json'));
    }
    this.lang.set(lang);
    document.documentElement.lang = lang;
    try { localStorage.setItem(KEY, lang); } catch { /* ignore */ }
  }

  t(key: string, params?: Record<string, string | number>): string {
    const lang = this.lang();
    let text = this.dict[lang][key] ?? this.dict.en[key] ?? key;
    if (params) {
      for (const [k, v] of Object.entries(params)) { text = text.split(`{{${k}}}`).join(String(v)); }
    }
    return text;
  }
}
