import { HttpErrorResponse, HttpHandlerFn, HttpInterceptorFn, HttpRequest } from '@angular/common/http';
import { inject } from '@angular/core';
import { catchError, switchMap, throwError } from 'rxjs';
import { environment } from '../../../environments/environment';
import { AuthService } from '../services/auth.service';
import { I18nService } from '../services/i18n.service';

const PUBLIC = ['/api/v1/auth/login', '/api/v1/auth/refresh'];

function withHeaders(req: HttpRequest<unknown>, token: string | null, lang: string): HttpRequest<unknown> {
  const headers: Record<string, string> = { 'Accept-Language': lang };
  if (token) { headers['Authorization'] = `Bearer ${token}`; }
  return req.clone({ setHeaders: headers });
}

/** Adds the access token and language; on a 401 refreshes the token once and retries. */
export const authInterceptor: HttpInterceptorFn = (req: HttpRequest<unknown>, next: HttpHandlerFn) => {
  const auth = inject(AuthService);
  const i18n = inject(I18nService);
  const isApi = req.url.startsWith(`${environment.apiUrl}/api/`);
  if (!isApi) { return next(req); }

  const isPublic = PUBLIC.some((p) => req.url.endsWith(p));
  const lang = i18n.lang();
  const sent = withHeaders(req, isPublic ? null : auth.accessToken, lang);

  return next(sent).pipe(
    catchError((err: unknown) => {
      if (err instanceof HttpErrorResponse && err.status === 401 && !isPublic && auth.isLoggedIn()) {
        return auth.refresh().pipe(
          switchMap((token) => {
            if (!token) { auth.expire(); return throwError(() => err); }
            return next(withHeaders(req, token, lang));
          }),
        );
      }
      return throwError(() => err);
    }),
  );
};
