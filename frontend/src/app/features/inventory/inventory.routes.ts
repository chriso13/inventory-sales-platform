import { Routes } from '@angular/router';

export const INVENTORY_ROUTES: Routes = [
  { path: '', loadComponent: () => import('./stock-list/stock-list').then((m) => m.StockList) },
  { path: 'transfers', loadComponent: () => import('./transfer-list/transfer-list').then((m) => m.TransferList) },
  { path: 'conversions', loadComponent: () => import('./conversion-page/conversion-page').then((m) => m.ConversionPage) },
  { path: 'movements', loadComponent: () => import('./movement-list/movement-list').then((m) => m.MovementList) },
];
