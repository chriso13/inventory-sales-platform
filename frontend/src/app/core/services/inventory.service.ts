import { Injectable } from '@angular/core';
import { Observable, map } from 'rxjs';
import { ConversionDto, InventoryDashboard, MovementDto, Paged, PageResponse, StockItemDto, TransferDto } from '../models/models';
import { ApiBase } from './api.base';
import { params, toPaged } from './api.util';

@Injectable({ providedIn: 'root' })
export class InventoryService extends ApiBase {
  items(f: { q?: string; lowStock?: boolean; outOfStock?: boolean; productType?: string; page?: number; size?: number }): Observable<Paged<StockItemDto>> {
    return this.http.get<PageResponse<StockItemDto>>(this.url('/inventory/items'), { params: params(f) }).pipe(map(toPaged));
  }
  item(productId: string): Observable<StockItemDto> { return this.http.get<StockItemDto>(this.url(`/inventory/items/${productId}`)); }
  movements(f: { productId?: string; type?: string; from?: string; to?: string; page?: number; size?: number }): Observable<Paged<MovementDto>> {
    return this.http.get<PageResponse<MovementDto>>(this.url('/inventory/movements'), { params: params(f) }).pipe(map(toPaged));
  }
  dashboard(): Observable<InventoryDashboard> { return this.http.get<InventoryDashboard>(this.url('/inventory/dashboard')); }
  stockIn(r: { productId: string; quantity: number; unitCost: number; reference: string | null }): Observable<StockItemDto> {
    return this.http.post<StockItemDto>(this.url('/inventory/stock-in'), r);
  }
  stockOut(r: { productId: string; quantity: number; reference: string | null; reason: string | null }): Observable<StockItemDto> {
    return this.http.post<StockItemDto>(this.url('/inventory/stock-out'), r);
  }
  adjust(r: { productId: string; newQuantity: number; reason: string }): Observable<StockItemDto> {
    return this.http.post<StockItemDto>(this.url('/inventory/adjustments'), r);
  }
  // ---- wholesale cases and conversion to retail units ----
  caseStockIn(r: { productId: string; cases: number; caseCost: number; reference: string | null }): Observable<MovementDto> {
    return this.http.post<MovementDto>(this.url('/inventory/cases/stock-in'), r);
  }
  caseAdjust(r: { productId: string; newCases: number; reason: string }): Observable<MovementDto> {
    return this.http.post<MovementDto>(this.url('/inventory/cases/adjustments'), r);
  }
  /** idempotencyKey: one value per confirmation; sending the same key again can never convert twice. */
  convert(r: { productId: string; cases: number; idempotencyKey: string; notes: string | null }): Observable<ConversionDto> {
    return this.http.post<ConversionDto>(this.url('/inventory/conversions'), r);
  }
  conversions(f: { q?: string; user?: string; branchId?: string; productId?: string; from?: string; to?: string; page?: number; size?: number }): Observable<Paged<ConversionDto>> {
    return this.http.get<PageResponse<ConversionDto>>(this.url('/inventory/conversions'), { params: params(f) }).pipe(map(toPaged));
  }

  // ---- transfers between branches ----
  transfers(f: { status?: string; page?: number; size?: number }): Observable<Paged<TransferDto>> {
    return this.http.get<PageResponse<TransferDto>>(this.url('/inventory/transfers'), { params: params(f) }).pipe(map(toPaged));
  }
  requestTransfer(r: { toBranchId: string; notes: string | null; items: { productId: string; quantity: number }[] }): Observable<TransferDto> {
    return this.http.post<TransferDto>(this.url('/inventory/transfers'), r);
  }
  approveTransfer(id: string): Observable<TransferDto> { return this.http.post<TransferDto>(this.url(`/inventory/transfers/${id}/approve`), {}); }
  rejectTransfer(id: string, reason: string): Observable<TransferDto> { return this.http.post<TransferDto>(this.url(`/inventory/transfers/${id}/reject`), { reason }); }
  cancelTransfer(id: string): Observable<TransferDto> { return this.http.post<TransferDto>(this.url(`/inventory/transfers/${id}/cancel`), {}); }
  /** items omitted = everything that was sent arrived. */
  receiveTransfer(id: string, items?: { productId: string; receivedQuantity: number }[]): Observable<TransferDto> {
    return this.http.post<TransferDto>(this.url(`/inventory/transfers/${id}/receive`), items ? { items } : {});
  }

  setMinLevel(productId: string, minStockLevel: number): Observable<StockItemDto> {
    return this.http.put<StockItemDto>(this.url(`/inventory/items/${productId}/min-level`), { minStockLevel });
  }
}
