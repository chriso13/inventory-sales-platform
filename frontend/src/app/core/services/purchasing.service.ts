import { Injectable } from '@angular/core';
import { Observable, map } from 'rxjs';
import { OrderableProduct, Paged, PageResponse, PoPolicy, PoRequest, PurchaseOrderDto, PurchaseOrderSummary } from '../models/models';
import { ApiBase } from './api.base';
import { params, toPaged } from './api.util';

@Injectable({ providedIn: 'root' })
export class PurchasingService extends ApiBase {
  orders(f: { status?: string; q?: string; page?: number; size?: number }): Observable<Paged<PurchaseOrderSummary>> {
    return this.http.get<PageResponse<PurchaseOrderSummary>>(this.url('/purchase-orders'), { params: params(f) }).pipe(map(toPaged));
  }
  order(id: string): Observable<PurchaseOrderDto> { return this.http.get<PurchaseOrderDto>(this.url(`/purchase-orders/${id}`)); }
  orderable(): Observable<OrderableProduct[]> { return this.http.get<OrderableProduct[]>(this.url('/purchase-orders/orderable-products')); }
  create(r: PoRequest): Observable<PurchaseOrderDto> { return this.http.post<PurchaseOrderDto>(this.url('/purchase-orders'), r); }
  update(id: string, r: PoRequest): Observable<PurchaseOrderDto> { return this.http.put<PurchaseOrderDto>(this.url(`/purchase-orders/${id}`), r); }
  submit(id: string): Observable<PurchaseOrderDto> { return this.http.post<PurchaseOrderDto>(this.url(`/purchase-orders/${id}/submit`), {}); }
  cancel(id: string): Observable<PurchaseOrderDto> { return this.http.post<PurchaseOrderDto>(this.url(`/purchase-orders/${id}/cancel`), {}); }
  approve(id: string, comment: string | null): Observable<PurchaseOrderDto> { return this.http.post<PurchaseOrderDto>(this.url(`/purchase-orders/${id}/approve`), { comment }); }
  reject(id: string, comment: string): Observable<PurchaseOrderDto> { return this.http.post<PurchaseOrderDto>(this.url(`/purchase-orders/${id}/reject`), { comment }); }
  receive(id: string, notes: string | null, lines: { poLineId: string; quantity: number }[]): Observable<PurchaseOrderDto> {
    return this.http.post<PurchaseOrderDto>(this.url(`/purchase-orders/${id}/receive`), { notes, lines });
  }
  close(id: string): Observable<PurchaseOrderDto> { return this.http.post<PurchaseOrderDto>(this.url(`/purchase-orders/${id}/close`), {}); }
  policy(): Observable<PoPolicy> { return this.http.get<PoPolicy>(this.url('/purchase-orders/policy')); }
  savePolicy(p: { tier1Limit: number; tier2Limit: number; allowSelfApproval: boolean }): Observable<PoPolicy> {
    return this.http.put<PoPolicy>(this.url('/purchase-orders/policy'), p);
  }
}
