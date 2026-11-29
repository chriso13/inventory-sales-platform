import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { AuthService } from '../services/auth.service';

/** Must be logged in; users who must change their password are sent to that page first. */
export const authGuard: CanActivateFn = (_route, state) => {
  const auth = inject(AuthService);
  const router = inject(Router);
  if (!auth.isLoggedIn()) { return router.createUrlTree(['/login']); }
  if (auth.mustChangePassword() && !state.url.startsWith('/change-password')) {
    return router.createUrlTree(['/change-password']);
  }
  return true;
};

/** Route data: { permissions: ['A','B'] } means any of them is enough. */
export const permissionGuard: CanActivateFn = (route) => {
  const auth = inject(AuthService);
  const router = inject(Router);
  const needed = (route.data['permissions'] as string[] | undefined) ?? [];
  return auth.hasAny(...needed) ? true : router.createUrlTree(['/forbidden']);
};
