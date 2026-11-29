import { Routes } from '@angular/router';
import { permissionGuard } from '../../core/guards/auth.guard';

export const CUSTOMER_ROUTES: Routes = [
  { path: '', loadComponent: () => import('./customer-list/customer-list').then((m) => m.CustomerList) },
  {
    path: 'new', canActivate: [permissionGuard], data: { permissions: ['CUSTOMER_MANAGE'] },
    loadComponent: () => import('./customer-form/customer-form').then((m) => m.CustomerForm),
  },
  {
    path: ':id/edit', canActivate: [permissionGuard], data: { permissions: ['CUSTOMER_MANAGE'] },
    loadComponent: () => import('./customer-form/customer-form').then((m) => m.CustomerForm),
  },
];
