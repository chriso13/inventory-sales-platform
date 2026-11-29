import { Routes } from '@angular/router';

export const PURCHASING_ROUTES: Routes = [
  { path: '', loadComponent: () => import('./order-list/order-list').then((m) => m.OrderList) },
];
