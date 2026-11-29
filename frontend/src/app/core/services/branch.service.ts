import { Injectable, signal } from '@angular/core';
import { Observable, tap } from 'rxjs';
import { Branch, BranchContext, Business, ExchangeRate } from '../models/models';
import { ApiBase } from './api.base';

@Injectable({ providedIn: 'root' })
export class BranchService extends ApiBase {
  private base(path = ''): string { return this.url(`/branches${path}`); }

  /** Filled by loadContext(); screens use it to hide branch pickers when the business has one shop. */
  readonly context = signal<BranchContext | null>(null);

  loadContext(): Observable<BranchContext> {
    return this.http.get<BranchContext>(this.base('/context')).pipe(tap((c) => this.context.set(c)));
  }

  business(): Observable<Business> { return this.http.get<Business>(this.base('/business')); }
  saveBusiness(b: Business): Observable<Business> { return this.http.put<Business>(this.base('/business'), b); }

  branches(): Observable<Branch[]> { return this.http.get<Branch[]>(this.base()); }
  createBranch(r: BranchRequest): Observable<Branch> { return this.http.post<Branch>(this.base(), r); }
  updateBranch(id: string, r: BranchRequest): Observable<Branch> { return this.http.put<Branch>(this.base(`/${id}`), r); }

  rates(): Observable<ExchangeRate[]> { return this.http.get<ExchangeRate[]>(this.base('/exchange-rates')); }
  saveRate(r: { fromCurrency: string; toCurrency: string; rate: number; effectiveDate: string }): Observable<ExchangeRate> {
    return this.http.post<ExchangeRate>(this.base('/exchange-rates'), r);
  }
  deleteRate(id: string): Observable<void> { return this.http.delete<void>(this.base(`/exchange-rates/${id}`)); }
}

export interface BranchRequest { code: string; name: string; address: string | null; phone: string | null; currency: string; active: boolean; }
