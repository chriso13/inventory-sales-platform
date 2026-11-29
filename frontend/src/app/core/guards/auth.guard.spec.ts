import { TestBed } from '@angular/core/testing';
import { ActivatedRouteSnapshot, Router, RouterStateSnapshot, UrlTree, provideRouter } from '@angular/router';
import { AuthService } from '../services/auth.service';
import { authGuard, permissionGuard } from './auth.guard';

function run(guard: typeof authGuard | typeof permissionGuard, url = '/x', data: Record<string, unknown> = {}) {
  return TestBed.runInInjectionContext(() =>
    guard({ data } as unknown as ActivatedRouteSnapshot, { url } as RouterStateSnapshot),
  );
}

describe('guards', () => {
  const state = { loggedIn: true, must: false, perms: [] as string[] };

  beforeEach(() => {
    state.loggedIn = true; state.must = false; state.perms = [];
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        {
          provide: AuthService,
          useValue: {
            isLoggedIn: () => state.loggedIn,
            mustChangePassword: () => state.must,
            hasAny: (...p: string[]) => p.length === 0 || p.some((x) => state.perms.includes(x)),
          },
        },
      ],
    });
  });

  const urlOf = (r: unknown) => TestBed.inject(Router).serializeUrl(r as UrlTree);

  it('sends anonymous users to /login', () => {
    state.loggedIn = false;
    expect(urlOf(run(authGuard))).toBe('/login');
  });

  it('sends users who must change their password to /change-password', () => {
    state.must = true;
    expect(urlOf(run(authGuard, '/dashboard'))).toBe('/change-password');
    expect(run(authGuard, '/change-password')).toBe(true);
  });

  it('lets normal sessions through', () => {
    expect(run(authGuard)).toBe(true);
  });

  it('checks route permissions (any of them)', () => {
    state.perms = ['SALE_VIEW'];
    expect(run(permissionGuard, '/', { permissions: ['SALE_VIEW', 'SALE_CREATE'] })).toBe(true);
    expect(urlOf(run(permissionGuard, '/', { permissions: ['USER_MANAGE'] }))).toBe('/forbidden');
  });
});
