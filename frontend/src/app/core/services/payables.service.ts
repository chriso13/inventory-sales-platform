import { Injectable } from '@angular/core';
import { Observable, map } from 'rxjs';
import { AgingDto, BillDto, BillRequest, BillSummary, BillableOrder, Paged, PageResponse } from '../models/models';
import { ApiBase } from './api.base';
import { params, toPaged } from './api.util';

@Injectable({ providedIn: 'root' })
export class PayablesService extends ApiBase {
  bills(f: { status?: string; overdue?: boolean; q?: string; page?: number; size?: number }): Observable<Paged<BillSummary>> {
    return this.http.get<PageResponse<BillSummary>>(this.url('/payables/bills'), { params: params(f) }).pipe(map(toPaged));
  }
  bill(id: string): Observable<BillDto> { return this.http.get<BillDto>(this.url(`/payables/bills/${id}`)); }
  billable(): Observable<BillableOrder[]> { return this.http.get<BillableOrder[]>(this.url('/payables/billable-orders')); }
  aging(): Observable<AgingDto> { return this.http.get<AgingDto>(this.url('/payables/aging')); }
  create(r: BillRequest): Observable<BillDto> { return this.http.post<BillDto>(this.url('/payables/bills'), r); }
  voidBill(id: string, reason: string): Observable<BillDto> { return this.http.post<BillDto>(this.url(`/payables/bills/${id}/void`), { reason }); }
  pay(id: string, p: { amount: number; method: string; paidOn: string | null; reference: string | null }): Observable<BillDto> {
    return this.http.post<BillDto>(this.url(`/payables/bills/${id}/payments`), p);
  }
  voidPayment(paymentId: string, reason: string): Observable<BillDto> {
    return this.http.post<BillDto>(this.url(`/payables/payments/${paymentId}/void`), { reason });
  }
}
