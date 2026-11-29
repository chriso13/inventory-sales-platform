import { Routes } from '@angular/router';
import { permissionGuard } from '../../core/guards/auth.guard';

export const PRODUCT_ROUTES: Routes = [
  { path: '', loadComponent: () => import('./product-list/product-list').then((m) => m.ProductList) },
  {
    path: 'new', canActivate: [permissionGuard], data: { permissions: ['PRODUCT_CREATE'] },
    loadComponent: () => import('./product-form/product-form').then((m) => m.ProductForm),
  },
  {
    path: 'categories', loadComponent: () => import('./category-list/category-list').then((m) => m.CategoryList),
  },
  {
    path: 'suppliers', loadComponent: () => import('./supplier-list/supplier-list').then((m) => m.SupplierList),
  },
  {
    path: ':id/edit', canActivate: [permissionGuard], data: { permissions: ['PRODUCT_EDIT'] },
    loadComponent: () => import('./product-form/product-form').then((m) => m.ProductForm),
  },
];
