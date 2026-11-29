import { Routes } from '@angular/router';

export const PAYABLES_ROUTES: Routes = [
  { path: '', loadComponent: () => import('./bill-list/bill-list').then((m) => m.BillList) },
];
