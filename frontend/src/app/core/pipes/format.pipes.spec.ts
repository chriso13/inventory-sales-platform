import { TestBed } from '@angular/core/testing';
import { signal } from '@angular/core';
import { I18nService } from '../services/i18n.service';
import { DateTimePipe, MoneyPipe, NumberPipe } from './format.pipes';
import { TranslatePipe } from './translate.pipe';

describe('pipes', () => {
  const lang = signal<'en' | 'fr'>('en');
  const t = vi.fn((k: string) => `T:${k}`);

  beforeEach(() => {
    lang.set('en');
    TestBed.configureTestingModule({
      providers: [{ provide: I18nService, useValue: { lang, t } }],
    });
  });

  it('formats money in the current language', () => {
    const pipe = TestBed.runInInjectionContext(() => new MoneyPipe());
    expect(pipe.transform(1234.5)).toBe('$1,234.50');
    lang.set('fr');
    expect(pipe.transform(1234.5).replace(/\s/g, ' ')).toContain('1 234,50');
    expect(pipe.transform(null)).toBe('—');
  });

  it('formats numbers', () => {
    const pipe = TestBed.runInInjectionContext(() => new NumberPipe());
    expect(pipe.transform(1500)).toBe('1,500');
    expect(pipe.transform(undefined)).toBe('—');
  });

  it('formats dates and handles empty values', () => {
    const pipe = TestBed.runInInjectionContext(() => new DateTimePipe());
    expect(pipe.transform(null)).toBe('—');
    expect(pipe.transform('2026-03-05T12:00:00Z', 'date')).toContain('2026');
    expect(pipe.transform('2026-03-05T12:00:00Z')).toMatch(/:/);
  });

  it('translates through the service', () => {
    const pipe = TestBed.runInInjectionContext(() => new TranslatePipe());
    expect(pipe.transform('a.b', { n: 1 })).toBe('T:a.b');
    expect(t).toHaveBeenCalledWith('a.b', { n: 1 });
  });
});
