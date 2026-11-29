import { Routes } from '@angular/router';

export const BRANCH_ROUTES: Routes = [
  { path: '', loadComponent: () => import('./branches-page/branches-page').then((m) => m.BranchesPage) },
];
