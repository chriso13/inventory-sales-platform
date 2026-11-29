import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { of, throwError } from 'rxjs';
import { AuthService } from '../../core/services/auth.service';
import { ThemeService } from '../../core/services/theme.service';
import { i18nStub } from '../../../testing/stubs';
import { Login } from './login';

describe('Login', () => {
  const auth = { login: vi.fn() };

  function make() {
    const f = TestBed.createComponent(Login);
    f.detectChanges();
    return f;
  }
  const type = (f: ReturnType<typeof make>, user: string, pw: string) => {
    const el: HTMLElement = f.nativeElement;
    const u = el.querySelector<HTMLInputElement>('#username')!;
    const p = el.querySelector<HTMLInputElement>('#password')!;
    u.value = user; u.dispatchEvent(new Event('input'));
    p.value = pw; p.dispatchEvent(new Event('input'));
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    f.detectChanges();
  };

  beforeEach(() => {
    auth.login.mockReset();
    TestBed.configureTestingModule({
      providers: [i18nStub, provideRouter([]), { provide: AuthService, useValue: auth }, { provide: ThemeService, useValue: { dark: () => false, toggle: () => undefined } }],
    });
  });

  it('does not call the server with empty fields', () => {
    const f = make();
    type(f, '', '');
    expect(auth.login).not.toHaveBeenCalled();
  });

  it('signs in and opens the dashboard', () => {
    auth.login.mockReturnValue(of({ mustChangePassword: false, user: { language: 'en' } }));
    const nav = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    const f = make();
    type(f, ' admin ', 'secret');
    expect(auth.login).toHaveBeenCalledWith('admin', 'secret');
    expect(nav).toHaveBeenCalledWith('/dashboard');
  });

  it('goes to the password page when a change is forced', () => {
    auth.login.mockReturnValue(of({ mustChangePassword: true, user: { language: 'fr' } }));
    const nav = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    type(make(), 'admin', 'x');
    expect(nav).toHaveBeenCalledWith('/change-password');
  });

  it('shows the server message on a wrong password', () => {
    auth.login.mockReturnValue(throwError(() => ({ status: 401, code: 'BAD_CREDENTIALS', message: 'Invalid username or password' })));
    const f = make();
    type(f, 'admin', 'nope');
    expect((f.nativeElement as HTMLElement).querySelector('.alert-danger')?.textContent).toContain('Invalid username or password');
  });
});
