import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { catchError, throwError } from 'rxjs';
import { ApiError } from '../models/models';

/** Turns any HTTP failure into an ApiError-like object that screens can show. */
export const errorInterceptor: HttpInterceptorFn = (req, next) =>
  next(req).pipe(
    catchError((err: unknown) => {
      if (err instanceof HttpErrorResponse) {
        const body = (err.error ?? {}) as Partial<ApiError>;
        const normalized: ApiError = {
          status: err.status,
          code: body.code ?? (err.status === 0 ? 'NETWORK' : `HTTP_${err.status}`),
          message: body.message ?? (err.status === 0 ? '' : err.statusText),
          details: body.details,
        };
        return throwError(() => normalized);
      }
      return throwError(() => err);
    }),
  );
