import { Routes } from '@angular/router';
import { authGuard, permissionGuard } from './core/guards/auth.guard';

export const routes: Routes = [
  { path: 'login', loadComponent: () => import('./layout/login/login').then((m) => m.Login), title: 'Login' },
  {
    path: 'change-password',
    canActivate: [authGuard],
    loadComponent: () => import('./features/account/change-password/change-password').then((m) => m.ChangePassword),
  },
  {
    path: '',
    canActivate: [authGuard],
    loadComponent: () => import('./layout/shell/shell').then((m) => m.Shell),
    children: [
      { path: '', pathMatch: 'full', redirectTo: 'dashboard' },
      { path: 'dashboard', loadChildren: () => import('./features/dashboard/dashboard.routes').then((m) => m.DASHBOARD_ROUTES) },
      {
        path: 'products', canActivate: [permissionGuard], data: { permissions: ['PRODUCT_VIEW'] },
        loadChildren: () => import('./features/products/products.routes').then((m) => m.PRODUCT_ROUTES),
      },
      {
        path: 'inventory', canActivate: [permissionGuard], data: { permissions: ['INVENTORY_VIEW'] },
        loadChildren: () => import('./features/inventory/inventory.routes').then((m) => m.INVENTORY_ROUTES),
      },
      {
        path: 'purchasing', canActivate: [permissionGuard], data: { permissions: ['PO_VIEW'] },
        loadChildren: () => import('./features/purchasing/purchasing.routes').then((m) => m.PURCHASING_ROUTES),
      },
      {
        path: 'payables', canActivate: [permissionGuard], data: { permissions: ['AP_VIEW'] },
        loadChildren: () => import('./features/payables/payables.routes').then((m) => m.PAYABLES_ROUTES),
      },
      {
        path: 'register', canActivate: [permissionGuard], data: { permissions: ['REGISTER_OPERATE', 'REGISTER_VIEW'] },
        loadChildren: () => import('./features/register/register.routes').then((m) => m.REGISTER_ROUTES),
      },
      {
        path: 'customers', canActivate: [permissionGuard], data: { permissions: ['CUSTOMER_VIEW'] },
        loadChildren: () => import('./features/customers/customers.routes').then((m) => m.CUSTOMER_ROUTES),
      },
      {
        path: 'pos', canActivate: [permissionGuard], data: { permissions: ['SALE_CREATE'] },
        loadComponent: () => import('./features/sales/pos/pos').then((m) => m.Pos),
      },
      {
        path: 'sales', canActivate: [permissionGuard], data: { permissions: ['SALE_VIEW'] },
        loadChildren: () => import('./features/sales/sales.routes').then((m) => m.SALES_ROUTES),
      },
      {
        path: 'credit', canActivate: [permissionGuard], data: { permissions: ['CREDIT_VIEW'] },
        loadChildren: () => import('./features/credit/credit.routes').then((m) => m.CREDIT_ROUTES),
      },
      {
        path: 'branches', canActivate: [permissionGuard], data: { permissions: ['BRANCH_VIEW', 'BUSINESS_MANAGE'] },
        loadChildren: () => import('./features/branches/branches.routes').then((m) => m.BRANCH_ROUTES),
      },
      {
        path: 'reports', canActivate: [permissionGuard], data: { permissions: ['REPORT_VIEW'] },
        loadChildren: () => import('./features/reports/reports.routes').then((m) => m.REPORT_ROUTES),
      },
      {
        path: 'notifications', canActivate: [permissionGuard], data: { permissions: ['NOTIFICATION_MANAGE'] },
        loadChildren: () => import('./features/notifications/notifications.routes').then((m) => m.NOTIFICATION_ROUTES),
      },
      {
        path: 'audit', canActivate: [permissionGuard], data: { permissions: ['AUDIT_VIEW', 'AUDIT_VIEW_FINANCIAL', 'AUDIT_VIEW_SECURITY'] },
        loadChildren: () => import('./features/audit/audit.routes').then((m) => m.AUDIT_ROUTES),
      },
      {
        path: 'users', canActivate: [permissionGuard], data: { permissions: ['USER_MANAGE'] },
        loadComponent: () => import('./features/users/user-list/user-list').then((m) => m.UserList),
      },
      {
        path: 'roles', canActivate: [permissionGuard], data: { permissions: ['ROLE_MANAGE'] },
        loadComponent: () => import('./features/users/role-list/role-list').then((m) => m.RoleList),
      },
      { path: 'account', loadComponent: () => import('./features/account/profile/profile').then((m) => m.Profile) },
      { path: 'forbidden', loadComponent: () => import('./layout/not-found/not-found').then((m) => m.NotFound), data: { forbidden: true } },
    ],
  },
  { path: '**', loadComponent: () => import('./layout/not-found/not-found').then((m) => m.NotFound) },
];
