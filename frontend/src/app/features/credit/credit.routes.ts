import { Routes } from '@angular/router';
import { permissionGuard } from '../../core/guards/auth.guard';

export const CREDIT_ROUTES: Routes = [
  { path: '', loadComponent: () => import('./credit-dashboard/credit-dashboard').then((m) => m.CreditDashboard) },
  { path: 'accounts', loadComponent: () => import('./credit-accounts/credit-accounts').then((m) => m.CreditAccounts) },
  { path: 'accounts/:id', loadComponent: () => import('./credit-account/credit-account').then((m) => m.CreditAccountPage) },
  { path: 'receivables', loadComponent: () => import('./receivables/receivables').then((m) => m.Receivables) },
  {
    path: 'settings', canActivate: [permissionGuard], data: { permissions: ['CREDIT_MANAGE'] },
    loadComponent: () => import('./credit-settings/credit-settings').then((m) => m.CreditSettingsPage),
  },
];
