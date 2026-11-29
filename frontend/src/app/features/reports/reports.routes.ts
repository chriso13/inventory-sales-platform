import { Routes } from '@angular/router';
import { permissionGuard } from '../../core/guards/auth.guard';

export const REPORT_ROUTES: Routes = [
  { path: '', loadComponent: () => import('./report-list/report-list').then((m) => m.ReportList) },
  {
    path: 'headers', canActivate: [permissionGuard], data: { permissions: ['REPORT_GENERATE'] },
    loadComponent: () => import('./header-list/header-list').then((m) => m.HeaderList),
  },
  {
    path: 'recipients', canActivate: [permissionGuard], data: { permissions: ['REPORT_MANAGE_RECIPIENTS'] },
    loadComponent: () => import('./recipient-list/recipient-list').then((m) => m.RecipientList),
  },
];
