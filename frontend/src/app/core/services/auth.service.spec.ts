import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { environment } from '../../../environments/environment';
import { TokenResponse } from '../models/models';
import { AuthService } from './auth.service';

const API = `${environment.apiUrl}/api/v1/auth`;

function token(over: Partial<TokenResponse> = {}): TokenResponse {
  return {
    accessToken: 'access-1', refreshToken: 'refresh-1', tokenType: 'Bearer', expiresIn: 900, mustChangePassword: false,
    user: { id: 'u1', username: 'admin', fullName: 'Admin', language: 'en', roles: ['ADMIN'], permissions: ['PRODUCT_VIEW', 'SALE_CREATE'], branchId: 'b1', homeBranchId: 'b1', headOffice: false },
    ...over,
  };
}

describe('AuthService', () => {
  let auth: AuthService;
  let http: HttpTestingController;

  beforeEach(() => {
    localStorage.clear();
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([{ path: 'login', children: [] }])] });
    auth = TestBed.inject(AuthService);
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  it('starts logged out', () => {
    expect(auth.isLoggedIn()).toBe(false);
    expect(auth.accessToken).toBeNull();
    expect(auth.has('PRODUCT_VIEW')).toBe(false);
  });

  it('stores the session after login and answers permission questions', () => {
    auth.login('admin', 'pw').subscribe();
    const req = http.expectOne(`${API}/login`);
    expect(req.request.body).toEqual({ username: 'admin', password: 'pw' });
    req.flush(token());
    expect(auth.isLoggedIn()).toBe(true);
    expect(auth.accessToken).toBe('access-1');
    expect(auth.has('PRODUCT_VIEW')).toBe(true);
    expect(auth.has('USER_MANAGE')).toBe(false);
    expect(auth.hasAny('USER_MANAGE', 'SALE_CREATE')).toBe(true);
    expect(auth.hasAny()).toBe(true);
    expect(JSON.parse(localStorage.getItem('isp.session') ?? '{}').accessToken).toBe('access-1');
  });

  it('flags a forced password change', () => {
    auth.login('admin', 'pw').subscribe();
    http.expectOne(`${API}/login`).flush(token({ mustChangePassword: true }));
    expect(auth.mustChangePassword()).toBe(true);
    auth.changePassword('a', 'b').subscribe();
    http.expectOne(`${API}/change-password`).flush(null);
    expect(auth.mustChangePassword()).toBe(false);
  });

  it('shares one refresh request between simultaneous callers', () => {
    auth.login('admin', 'pw').subscribe();
    http.expectOne(`${API}/login`).flush(token());
    const results: (string | null)[] = [];
    auth.refresh().subscribe((t) => results.push(t));
    auth.refresh().subscribe((t) => results.push(t));
    const reqs = http.match(`${API}/refresh`);
    expect(reqs.length).toBe(1);
    expect(reqs[0].request.body).toEqual({ refreshToken: 'refresh-1' });
    reqs[0].flush(token({ accessToken: 'access-2', refreshToken: 'refresh-2' }));
    expect(results).toEqual(['access-2', 'access-2']);
    expect(auth.accessToken).toBe('access-2');
  });

  it('clears the session when the refresh token is rejected', () => {
    auth.login('admin', 'pw').subscribe();
    http.expectOne(`${API}/login`).flush(token());
    let out: string | null = 'x';
    auth.refresh().subscribe((t) => (out = t));
    http.expectOne(`${API}/refresh`).flush({}, { status: 401, statusText: 'Unauthorized' });
    expect(out).toBeNull();
    expect(auth.isLoggedIn()).toBe(false);
  });

  it('logout clears the session and tells the server', () => {
    auth.login('admin', 'pw').subscribe();
    http.expectOne(`${API}/login`).flush(token());
    auth.logout();
    http.expectOne(`${API}/logout`).flush(null);
    expect(auth.isLoggedIn()).toBe(false);
    expect(localStorage.getItem('isp.session')).toBeNull();
  });

  it('restores a saved session', () => {
    localStorage.setItem('isp.session', JSON.stringify({ accessToken: 'a', refreshToken: 'r', mustChangePassword: false, user: token().user }));
    const again = TestBed.runInInjectionContext(() => new AuthService());
    expect(again.isLoggedIn()).toBe(true);
  });

  it('head office switches the working branch and the session follows', () => {
    auth.login('admin', 'pw').subscribe();
    http.expectOne(`${API}/login`).flush(token({ user: { ...token().user, headOffice: true } }));
    auth.switchBranch(null).subscribe();
    const req = http.expectOne(`${API}/switch-branch`);
    expect(req.request.body).toEqual({ refreshToken: 'refresh-1', branchId: null, allBranches: true });
    req.flush(token({ refreshToken: 'refresh-2', user: { ...token().user, headOffice: true, branchId: null } }));
    expect(auth.branchId()).toBeNull();
    expect(auth.headOffice()).toBe(true);
  });
});
