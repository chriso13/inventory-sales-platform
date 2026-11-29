import { Injectable } from '@angular/core';
import { Observable, map } from 'rxjs';
import {
  AccountDto, CatalogItem, CreatePaymentRequest, CreateSaleRequest, Paged, PageResponse, PaymentDto, Receipt, ReturnDto,
  SaleDto, SaleSummary,
} from '../models/models';
import { ApiBase } from './api.base';
import { params, toPaged } from './api.util';

@Injectable({ providedIn: 'root' })
export class SalesService extends ApiBase {
  catalog(q: string, customerId?: string, page = 0, size = 48): Observable<CatalogItem[]> {
    return this.http.get<PageResponse<CatalogItem>>(this.url('/sales/catalog'), { params: params({ q, customerId, page, size }) }).pipe(map((r) => r.content));
  }
  create(r: CreateSaleRequest): Observable<SaleDto> { return this.http.post<SaleDto>(this.url('/sales'), r); }
  search(f: { q?: string; status?: string; customerId?: string; from?: string; to?: string; page?: number; size?: number }): Observable<Paged<SaleSummary>> {
    return this.http.get<PageResponse<SaleSummary>>(this.url('/sales'), { params: params(f) }).pipe(map(toPaged));
  }
  get(id: string): Observable<SaleDto> { return this.http.get<SaleDto>(this.url(`/sales/${id}`)); }
  receipt(id: string): Observable<Receipt> { return this.http.get<Receipt>(this.url(`/sales/${id}/receipt`)); }
  cancel(id: string, reason: string): Observable<SaleDto> { return this.http.post<SaleDto>(this.url(`/sales/${id}/cancel`), { reason }); }
  returns(id: string): Observable<ReturnDto[]> { return this.http.get<ReturnDto[]>(this.url(`/sales/${id}/returns`)); }
  createReturn(id: string, items: { productId: string; quantity: number; unit?: 'UNIT' | 'CASE' }[], reason: string): Observable<ReturnDto> {
    return this.http.post<ReturnDto>(this.url(`/sales/${id}/returns`), { items, reason });
  }
  /** Development helper: finish a card payment without Stripe (mock gateway). */
  devCardResult(paymentId: string, outcome: string): Observable<PaymentDto> {
    return this.http.post<PaymentDto>(this.url(`/payments/${paymentId}/dev/card-result`), { outcome });
  }

  account(saleId: string): Observable<AccountDto> { return this.http.get<AccountDto>(this.url(`/payments/sale/${saleId}`)); }
  pay(r: CreatePaymentRequest): Observable<PaymentDto> { return this.http.post<PaymentDto>(this.url('/payments'), r); }
  clearCheck(id: string): Observable<PaymentDto> { return this.http.post<PaymentDto>(this.url(`/payments/${id}/clear`), {}); }
  bounceCheck(id: string, reason: string): Observable<PaymentDto> { return this.http.post<PaymentDto>(this.url(`/payments/${id}/bounce`), { reason }); }
  cancelPayment(id: string): Observable<PaymentDto> { return this.http.post<PaymentDto>(this.url(`/payments/${id}/cancel`), {}); }
  syncPayment(id: string): Observable<PaymentDto> { return this.http.post<PaymentDto>(this.url(`/payments/${id}/sync`), {}); }
  refund(id: string, amount: number, reason: string): Observable<unknown> {
    return this.http.post<unknown>(this.url(`/payments/${id}/refunds`), { amount, reason });
  }
}
