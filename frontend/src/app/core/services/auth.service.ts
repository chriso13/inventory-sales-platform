import { HttpClient } from '@angular/common/http';
import { Injectable, computed, inject, signal } from '@angular/core';
import { Router } from '@angular/router';
import { Observable, catchError, finalize, map, of, shareReplay, tap } from 'rxjs';
import { environment } from '../../../environments/environment';
import { TokenResponse, UserSummary } from '../models/models';

const KEY = 'isp.session';

interface Session { accessToken: string; refreshToken: string; user: UserSummary; mustChangePassword: boolean; }

@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly http = inject(HttpClient);
  private readonly router = inject(Router);
  private readonly base = `${environment.apiUrl}/api/v1/auth`;
  private refreshing$: Observable<string | null> | null = null;

  private readonly session = signal<Session | null>(this.load());

  readonly user = computed(() => this.session()?.user ?? null);
  readonly isLoggedIn = computed(() => this.session() !== null);
  readonly mustChangePassword = computed(() => this.session()?.mustChangePassword ?? false);

  /** The branch this session works in; null for head office in All branches mode. */
  readonly branchId = computed(() => this.session()?.user.branchId ?? null);
  readonly headOffice = computed(() => this.session()?.user.headOffice ?? false);

  get accessToken(): string | null { return this.session()?.accessToken ?? null; }

  login(username: string, password: string): Observable<TokenResponse> {
    return this.http.post<TokenResponse>(`${this.base}/login`, { username, password }).pipe(
      tap((r) => this.store(r)),
    );
  }

  /** Head office: work in another branch (or All branches with null). The session is replaced; reload data afterwards. */
  switchBranch(branchId: string | null): Observable<TokenResponse> {
    const current = this.session();
    if (!current) { return of(null as unknown as TokenResponse); }
    return this.http.post<TokenResponse>(`${this.base}/switch-branch`, {
      refreshToken: current.refreshToken, branchId, allBranches: branchId === null,
    }).pipe(tap((r) => this.store(r)));
  }

  /** Gets a new access token. Calls made at the same time share one request. */
  refresh(): Observable<string | null> {
    const current = this.session();
    if (!current) { return of(null); }
    if (!this.refreshing$) {
      this.refreshing$ = this.http.post<TokenResponse>(`${this.base}/refresh`, { refreshToken: current.refreshToken }).pipe(
        tap((r) => this.store(r)),
        map((r) => r.accessToken as string | null),
        catchError(() => { this.clear(); return of(null); }),
        finalize(() => { this.refreshing$ = null; }),
        shareReplay(1),
      );
    }
    return this.refreshing$;
  }

  changePassword(currentPassword: string, newPassword: string): Observable<void> {
    return this.http.post<void>(`${this.base}/change-password`, { currentPassword, newPassword }).pipe(
      tap(() => {
        const s = this.session();
        if (s) { this.persist({ ...s, mustChangePassword: false }); }
      }),
    );
  }

  logout(): void {
    const s = this.session();
    if (s) {
      this.http.post(`${this.base}/logout`, { refreshToken: s.refreshToken }).pipe(catchError(() => of(null))).subscribe();
    }
    this.clear();
    void this.router.navigateByUrl('/login');
  }

  /** Called when the refresh token is no longer valid. */
  expire(): void {
    this.clear();
    void this.router.navigateByUrl('/login');
  }

  has(permission: string): boolean {
    return this.user()?.permissions.includes(permission) ?? false;
  }

  hasAny(...permissions: string[]): boolean {
    return permissions.length === 0 || permissions.some((p) => this.has(p));
  }

  setLanguage(language: string): void {
    const s = this.session();
    if (s) { this.persist({ ...s, user: { ...s.user, language } }); }
  }

  private store(r: TokenResponse): void {
    this.persist({ accessToken: r.accessToken, refreshToken: r.refreshToken, user: r.user, mustChangePassword: r.mustChangePassword });
  }

  private persist(s: Session): void {
    this.session.set(s);
    try { localStorage.setItem(KEY, JSON.stringify(s)); } catch { /* private mode: stay in memory */ }
  }

  private clear(): void {
    this.session.set(null);
    try { localStorage.removeItem(KEY); } catch { /* ignore */ }
  }

  private load(): Session | null {
    try {
      const raw = localStorage.getItem(KEY);
      return raw ? (JSON.parse(raw) as Session) : null;
    } catch {
      return null;
    }
  }
}
