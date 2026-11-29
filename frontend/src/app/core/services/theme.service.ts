import { Injectable, signal } from '@angular/core';

const KEY = 'isp.theme';

@Injectable({ providedIn: 'root' })
export class ThemeService {
  readonly dark = signal(false);

  init(): void {
    let saved: string | null = null;
    try { saved = localStorage.getItem(KEY); } catch { /* ignore */ }
    const prefersDark = typeof matchMedia === 'function' && matchMedia('(prefers-color-scheme: dark)').matches;
    this.apply(saved ? saved === 'dark' : prefersDark);
  }

  toggle(): void {
    this.apply(!this.dark());
    try { localStorage.setItem(KEY, this.dark() ? 'dark' : 'light'); } catch { /* ignore */ }
  }

  private apply(dark: boolean): void {
    this.dark.set(dark);
    document.documentElement.setAttribute('data-theme', dark ? 'dark' : 'light');
  }
}
