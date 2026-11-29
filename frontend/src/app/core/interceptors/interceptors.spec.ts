import { TestBed } from '@angular/core/testing';
import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { environment } from '../../../environments/environment';
import { ApiError } from '../models/models';
import { AuthService } from '../services/auth.service';
import { I18nService } from '../services/i18n.service';
import { authInterceptor } from './auth.interceptor';
import { errorInterceptor } from './error.interceptor';
import { signal } from '@angular/core';
import * as rxjs from 'rxjs';

const URL = `${environment.apiUrl}/api/v1/products`;

describe('HTTP interceptors', () => {
  let http: HttpClient;
  let ctrl: HttpTestingController;
  let auth: { accessToken: string | null; isLoggedIn: () => boolean; refresh: ReturnType<typeof vi.fn>; expire: ReturnType<typeof vi.fn> };

  beforeEach(() => {
    auth = { accessToken: 'tok-1', isLoggedIn: () => true, refresh: vi.fn(), expire: vi.fn() };
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([errorInterceptor, authInterceptor])),
        provideHttpClientTesting(),
        provideRouter([]),
        { provide: AuthService, useValue: auth },
        { provide: I18nService, useValue: { lang: signal('fr'), t: (k: string) => k } },
      ],
    });
    http = TestBed.inject(HttpClient);
    ctrl = TestBed.inject(HttpTestingController);
  });
  afterEach(() => ctrl.verify());

  it('adds the bearer token and Accept-Language to API calls', () => {
    http.get(URL).subscribe();
    const r = ctrl.expectOne(URL);
    expect(r.request.headers.get('Authorization')).toBe('Bearer tok-1');
    expect(r.request.headers.get('Accept-Language')).toBe('fr');
    r.flush({});
  });

  it('does not send the token to the login endpoint or to other hosts', () => {
    http.post(`${environment.apiUrl}/api/v1/auth/login`, {}).subscribe();
    expect(ctrl.expectOne(`${environment.apiUrl}/api/v1/auth/login`).request.headers.has('Authorization')).toBe(false);
    http.get('https://example.org/x.json').subscribe();
    expect(ctrl.expectOne('https://example.org/x.json').request.headers.has('Authorization')).toBe(false);
  });

  it('refreshes the token once on 401 and retries the call', () => {
    const { of } = rxjs;
    auth.refresh.mockReturnValue(of('tok-2'));
    let body: unknown;
    http.get(URL).subscribe((b) => (body = b));
    ctrl.expectOne(URL).flush({}, { status: 401, statusText: 'Unauthorized' });
    const retry = ctrl.expectOne(URL);
    expect(retry.request.headers.get('Authorization')).toBe('Bearer tok-2');
    retry.flush({ ok: true });
    expect(body).toEqual({ ok: true });
    expect(auth.refresh).toHaveBeenCalledTimes(1);
  });

  it('ends the session when refreshing fails', () => {
    const { of } = rxjs;
    auth.refresh.mockReturnValue(of(null));
    let err: ApiError | undefined;
    http.get(URL).subscribe({ error: (e: ApiError) => (err = e) });
    ctrl.expectOne(URL).flush({ message: 'expired' }, { status: 401, statusText: 'Unauthorized' });
    expect(auth.expire).toHaveBeenCalled();
    expect(err?.status).toBe(401);
  });

  it('turns failures into ApiError objects', () => {
    let err: ApiError | undefined;
    http.get(URL).subscribe({ error: (e: ApiError) => (err = e) });
    ctrl.expectOne(URL).flush({ code: 'PRODUCT_NOT_FOUND', message: 'No product', details: { id: 'x' } }, { status: 404, statusText: 'Not Found' });
    expect(err).toEqual({ status: 404, code: 'PRODUCT_NOT_FOUND', message: 'No product', details: { id: 'x' } });
  });

  it('reports a network failure with code NETWORK', () => {
    let err: ApiError | undefined;
    http.get(URL).subscribe({ error: (e: ApiError) => (err = e) });
    ctrl.expectOne(URL).error(new ProgressEvent('error'));
    expect(err?.code).toBe('NETWORK');
  });
});

