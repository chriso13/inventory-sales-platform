import { Injectable } from '@angular/core';
import { Observable, map } from 'rxjs';
import {
  CreditAccount, CreditBalance, CreditCustomerOption, CreditDashboard, CreditPayment, CreditPaymentRequest,
  CreditPurchase, CreditSettings, ReceivableAging, CreditStatement, CreditStatus, CreditTransaction, Paged, PageResponse,
} from '../models/models';
import { ApiBase } from './api.base';
import { params, toPaged } from './api.util';

@Injectable({ providedIn: 'root' })
export class CreditService extends ApiBase {
  private base(path: string): string { return this.url(`/credits${path}`); }

  accounts(f: { q?: string; status?: string; page?: number; size?: number }): Observable<Paged<CreditAccount>> {
    return this.http.get<PageResponse<CreditAccount>>(this.base('/accounts'), { params: params(f) }).pipe(map(toPaged));
  }
  account(id: string): Observable<CreditAccount> { return this.http.get<CreditAccount>(this.base(`/accounts/${id}`)); }
  accountOfCustomer(customerId: string): Observable<CreditAccount> {
    return this.http.get<CreditAccount>(this.base(`/accounts/customer/${customerId}`));
  }
  /** What the POS needs. Fails with 404 when the customer has no credit account. */
  balanceOfCustomer(customerId: string): Observable<CreditBalance> {
    return this.http.get<CreditBalance>(this.base(`/accounts/customer/${customerId}/balance`));
  }
  customersWithoutAccount(q: string): Observable<CreditCustomerOption[]> {
    return this.http.get<PageResponse<CreditCustomerOption>>(this.base('/customers'), { params: params({ q, size: 10 }) })
      .pipe(map((r) => r.content));
  }
  create(r: { customerId: string; creditLimit: number; expiresOn: string | null; notes: string | null }): Observable<CreditAccount> {
    return this.http.post<CreditAccount>(this.base('/accounts'), r);
  }
  setLimit(id: string, creditLimit: number, expiresOn: string | null, reason: string): Observable<CreditAccount> {
    return this.http.put<CreditAccount>(this.base(`/accounts/${id}/limit`), { creditLimit, expiresOn, reason });
  }
  setStatus(id: string, status: CreditStatus, reason: string | null): Observable<CreditAccount> {
    return this.http.put<CreditAccount>(this.base(`/accounts/${id}/status`), { status, reason });
  }
  transactions(id: string, f: { type?: string; page?: number; size?: number }): Observable<Paged<CreditTransaction>> {
    return this.http.get<PageResponse<CreditTransaction>>(this.base(`/accounts/${id}/transactions`), { params: params(f) }).pipe(map(toPaged));
  }
  purchases(id: string): Observable<CreditPurchase[]> { return this.http.get<CreditPurchase[]>(this.base(`/accounts/${id}/purchases`)); }
  payments(id: string, page = 0): Observable<Paged<CreditPayment>> {
    return this.http.get<PageResponse<CreditPayment>>(this.base(`/accounts/${id}/payments`), { params: params({ page, size: 25 }) }).pipe(map(toPaged));
  }
  statement(id: string, from?: string, to?: string): Observable<CreditStatement> {
    return this.http.get<CreditStatement>(this.base(`/accounts/${id}/statement`), { params: params({ from, to }) });
  }
  /** The CSV needs the sign-in header, so it is fetched here and saved by the caller. */
  statementCsv(id: string, from?: string, to?: string): Observable<Blob> {
    return this.http.get(this.base(`/accounts/${id}/statement.csv`), { params: params({ from, to }), responseType: 'blob' });
  }
  receivablesAging(asOf?: string): Observable<ReceivableAging> {
    return this.http.get<ReceivableAging>(this.base('/receivables/aging'), { params: params({ asOf }) });
  }
  writeOff(purchaseId: string, reason: string): Observable<CreditPurchase> {
    return this.http.post<CreditPurchase>(this.base(`/receivables/purchases/${purchaseId}/write-off`), { reason });
  }
  dashboard(): Observable<CreditDashboard> { return this.http.get<CreditDashboard>(this.base('/dashboard')); }
  settings(): Observable<CreditSettings> { return this.http.get<CreditSettings>(this.base('/settings')); }
  saveSettings(s: { paymentTermDays: number; reminderDaysBefore: number; remindersEnabled: boolean }): Observable<CreditSettings> {
    return this.http.put<CreditSettings>(this.base('/settings'), s);
  }
  runReminders(): Observable<unknown> { return this.http.post<unknown>(this.base('/settings/run-reminders'), {}); }

  chargeSale(saleId: string): Observable<CreditPurchase> { return this.http.post<CreditPurchase>(this.base('/purchases'), { saleId }); }
  pay(r: CreditPaymentRequest, key: string): Observable<CreditPayment> {
    return this.http.post<CreditPayment>(this.base('/payments'), r, { headers: { 'Idempotency-Key': key } });
  }
  clearCheck(id: string): Observable<CreditPayment> { return this.http.post<CreditPayment>(this.base(`/payments/${id}/clear`), {}); }
  bounceCheck(id: string, reason: string): Observable<CreditPayment> {
    return this.http.post<CreditPayment>(this.base(`/payments/${id}/bounce`), { reason });
  }
  /** Development card gateway: decide the outcome of a pending card repayment. */
  cardResult(id: string, outcome: 'SUCCEEDED' | 'FAILED'): Observable<CreditPayment> {
    return this.http.post<CreditPayment>(this.base(`/payments/${id}/card-result`), { outcome, reason: outcome === 'FAILED' ? 'Declined' : null });
  }
}
