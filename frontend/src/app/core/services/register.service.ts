import { Injectable } from '@angular/core';
import { Observable, map } from 'rxjs';
import { CashRegister, Paged, PageResponse, RegisterSettings, ShiftDto, ShiftSummary } from '../models/models';
import { ApiBase } from './api.base';
import { params, toPaged } from './api.util';

@Injectable({ providedIn: 'root' })
export class RegisterService extends ApiBase {
  registers(): Observable<CashRegister[]> { return this.http.get<CashRegister[]>(this.url('/registers')); }
  createRegister(name: string): Observable<CashRegister> { return this.http.post<CashRegister>(this.url('/registers'), { name }); }
  updateRegister(id: string, name: string, active: boolean): Observable<CashRegister> {
    return this.http.put<CashRegister>(this.url(`/registers/${id}`), { name, active });
  }
  settings(): Observable<RegisterSettings> { return this.http.get<RegisterSettings>(this.url('/registers/settings')); }
  saveSettings(s: RegisterSettings): Observable<RegisterSettings> { return this.http.put<RegisterSettings>(this.url('/registers/settings'), s); }

  shifts(f: { status?: string; needsReview?: boolean; page?: number; size?: number }): Observable<Paged<ShiftSummary>> {
    return this.http.get<PageResponse<ShiftSummary>>(this.url('/registers/shifts'), { params: params(f) }).pipe(map(toPaged));
  }
  /** Your open shift, or null (the server answers 204). */
  current(): Observable<ShiftDto | null> { return this.http.get<ShiftDto | null>(this.url('/registers/shifts/current')); }
  shift(id: string): Observable<ShiftDto> { return this.http.get<ShiftDto>(this.url(`/registers/shifts/${id}`)); }
  open(registerId: string, openingFloat: number): Observable<ShiftDto> {
    return this.http.post<ShiftDto>(this.url('/registers/shifts'), { registerId, openingFloat });
  }
  movement(id: string, type: 'PAID_IN' | 'PAID_OUT', amount: number, reason: string): Observable<ShiftDto> {
    return this.http.post<ShiftDto>(this.url(`/registers/shifts/${id}/movements`), { type, amount, reason });
  }
  close(id: string, countedCash: number, notes: string | null): Observable<ShiftDto> {
    return this.http.post<ShiftDto>(this.url(`/registers/shifts/${id}/close`), { countedCash, notes });
  }
  review(id: string, note: string | null): Observable<ShiftDto> {
    return this.http.post<ShiftDto>(this.url(`/registers/shifts/${id}/review`), { note });
  }
}
