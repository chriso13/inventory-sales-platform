import { signal } from '@angular/core';
import { I18nService } from '../app/core/services/i18n.service';

/** Translation stub for component tests: returns the key (with parameters appended). */
export const i18nStub = {
  provide: I18nService,
  useValue: {
    lang: signal<'en' | 'fr'>('en'),
    t: (key: string, params?: Record<string, string | number>) => (params ? `${key} ${JSON.stringify(params)}` : key),
    use: () => Promise.resolve(),
    init: () => Promise.resolve(),
  },
};

export function fakePage<T>(items: T[]) {
  return { content: items, page: { size: 20, number: 0, totalElements: items.length, totalPages: 1 } };
}
