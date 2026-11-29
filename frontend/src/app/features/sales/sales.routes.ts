import { Routes } from '@angular/router';

export const SALES_ROUTES: Routes = [
  { path: '', loadComponent: () => import('./sale-list/sale-list').then((m) => m.SaleList) },
  { path: ':id', loadComponent: () => import('./sale-detail/sale-detail').then((m) => m.SaleDetail) },
  { path: ':id/receipt', loadComponent: () => import('./receipt/receipt').then((m) => m.ReceiptView) },
];
