import { Injectable } from '@angular/core';
import { Observable, map } from 'rxjs';
import { BranchAssignment, CategoryDto, CategoryNode, Paged, PageResponse, ProductDto, ProductRequest, ProductStatus, SupplierDto } from '../models/models';
import { ApiBase } from './api.base';
import { params, toPaged } from './api.util';

export interface SupplierRequest {
  name: string; contactName: string | null; email: string | null; phone: string | null; address: string | null; active: boolean;
  taxId?: string | null; currency?: string; paymentTermsDays?: number; notes?: string | null;
}
export interface CategoryRequest { name: string; description: string | null; parentId: string | null; active: boolean; }

@Injectable({ providedIn: 'root' })
export class ProductService extends ApiBase {
  search(f: { q?: string; categoryId?: string; supplierId?: string; status?: string; page?: number; size?: number }): Observable<Paged<ProductDto>> {
    return this.http
      .get<PageResponse<ProductDto>>(this.url('/products'), { params: params({ ...f, sort: 'name,asc' }) })
      .pipe(map(toPaged));
  }
  get(id: string): Observable<ProductDto> { return this.http.get<ProductDto>(this.url(`/products/${id}`)); }
  create(r: ProductRequest): Observable<ProductDto> { return this.http.post<ProductDto>(this.url('/products'), r); }
  update(id: string, r: ProductRequest): Observable<ProductDto> { return this.http.put<ProductDto>(this.url(`/products/${id}`), r); }
  setStatus(id: string, status: ProductStatus): Observable<ProductDto> {
    return this.http.patch<ProductDto>(this.url(`/products/${id}/status`), { status });
  }
  remove(id: string): Observable<void> { return this.http.delete<void>(this.url(`/products/${id}`)); }

  /** The whole business catalogue, to make a product available in the working branch. */
  catalog(f: { q?: string; page?: number; size?: number }): Observable<Paged<ProductDto>> {
    return this.http
      .get<PageResponse<ProductDto>>(this.url('/products/catalog'), { params: params({ ...f, sort: 'name,asc' }) })
      .pipe(map(toPaged));
  }
  /** Make the product available in a branch; priceOverride null = business-wide price. */
  assign(id: string, branchId: string, priceOverride: number | null): Observable<BranchAssignment> {
    return this.http.put<BranchAssignment>(this.url(`/products/${id}/branches/${branchId}`), { priceOverride });
  }
  unassign(id: string, branchId: string): Observable<void> {
    return this.http.delete<void>(this.url(`/products/${id}/branches/${branchId}`));
  }

  categories(): Observable<CategoryDto[]> {
    return this.http.get<CategoryDto[] | PageResponse<CategoryDto>>(this.url('/categories')).pipe(
      map((r) => (Array.isArray(r) ? r : r.content)),
    );
  }
  categoryTree(): Observable<CategoryNode[]> { return this.http.get<CategoryNode[]>(this.url('/categories/tree')); }
  createCategory(r: CategoryRequest): Observable<CategoryDto> { return this.http.post<CategoryDto>(this.url('/categories'), r); }
  updateCategory(id: string, r: CategoryRequest): Observable<CategoryDto> { return this.http.put<CategoryDto>(this.url(`/categories/${id}`), r); }
  deleteCategory(id: string): Observable<void> { return this.http.delete<void>(this.url(`/categories/${id}`)); }

  suppliers(): Observable<SupplierDto[]> {
    return this.http.get<SupplierDto[] | PageResponse<SupplierDto>>(this.url('/suppliers')).pipe(
      map((r) => (Array.isArray(r) ? r : r.content)),
    );
  }
  createSupplier(r: SupplierRequest): Observable<SupplierDto> { return this.http.post<SupplierDto>(this.url('/suppliers'), r); }
  updateSupplier(id: string, r: SupplierRequest): Observable<SupplierDto> { return this.http.put<SupplierDto>(this.url(`/suppliers/${id}`), r); }
  deleteSupplier(id: string): Observable<void> { return this.http.delete<void>(this.url(`/suppliers/${id}`)); }
}
