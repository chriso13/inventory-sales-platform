import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { I18nService } from './i18n.service';

describe('I18nService', () => {
  let svc: I18nService;
  let http: HttpTestingController;

  beforeEach(() => {
    localStorage.clear();
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    svc = TestBed.inject(I18nService);
    http = TestBed.inject(HttpTestingController);
  });

  it('loads a language, replaces {{params}} and falls back to English then to the key', async () => {
    const p = svc.use('en');
    http.expectOne('i18n/en.json').flush({ 'hello': 'Hello {{name}}', 'only.en': 'English only' });
    await p;
    expect(svc.t('hello', { name: 'Ana' })).toBe('Hello Ana');

    const q = svc.use('fr');
    http.expectOne('i18n/fr.json').flush({ 'hello': 'Bonjour {{name}}' });
    await q;
    expect(svc.lang()).toBe('fr');
    expect(svc.t('hello', { name: 'Ana' })).toBe('Bonjour Ana');
    expect(svc.t('only.en')).toBe('English only');
    expect(svc.t('missing.key')).toBe('missing.key');
    expect(localStorage.getItem('isp.lang')).toBe('fr');
  });

  it('remembers the saved language on init', async () => {
    localStorage.setItem('isp.lang', 'fr');
    const p = svc.init();
    http.expectOne('i18n/fr.json').flush({});
    await Promise.resolve();
    http.expectOne('i18n/en.json').flush({});
    await p;
    expect(svc.lang()).toBe('fr');
  });
});
