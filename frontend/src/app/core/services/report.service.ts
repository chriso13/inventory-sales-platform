import { Injectable } from '@angular/core';
import { Observable, map } from 'rxjs';
import {
  GenerateReportRequest, Paged, PageResponse, RecipientDto, RecipientRequest, ReportDto, ReportHeaderDto, ReportHeaderRequest,
} from '../models/models';
import { ApiBase } from './api.base';
import { params, toPaged } from './api.util';

@Injectable({ providedIn: 'root' })
export class ReportService extends ApiBase {
  list(f: { type?: string; page?: number; size?: number }): Observable<Paged<ReportDto>> {
    return this.http.get<PageResponse<ReportDto>>(this.url('/reports'), { params: params(f) }).pipe(map(toPaged));
  }
  get(id: string): Observable<ReportDto> { return this.http.get<ReportDto>(this.url(`/reports/${id}`)); }
  generate(r: GenerateReportRequest): Observable<ReportDto> { return this.http.post<ReportDto>(this.url('/reports/generate'), r); }
  download(id: string, format: string): Observable<Blob> {
    return this.http.get(this.url(`/reports/${id}/download`), { params: params({ format }), responseType: 'blob' });
  }
  recipients(): Observable<RecipientDto[]> {
    return this.http.get<RecipientDto[] | PageResponse<RecipientDto>>(this.url('/reports/recipients')).pipe(
      map((r) => (Array.isArray(r) ? r : r.content)),
    );
  }
  addRecipient(r: RecipientRequest): Observable<RecipientDto> { return this.http.post<RecipientDto>(this.url('/reports/recipients'), r); }
  updateRecipient(id: string, r: RecipientRequest): Observable<RecipientDto> { return this.http.put<RecipientDto>(this.url(`/reports/recipients/${id}`), r); }
  deleteRecipient(id: string): Observable<void> { return this.http.delete<void>(this.url(`/reports/recipients/${id}`)); }
  headers(): Observable<ReportHeaderDto[]> { return this.http.get<ReportHeaderDto[]>(this.url('/reports/headers')); }
  addHeader(h: ReportHeaderRequest): Observable<ReportHeaderDto> { return this.http.post<ReportHeaderDto>(this.url('/reports/headers'), h); }
  updateHeader(id: string, h: ReportHeaderRequest): Observable<ReportHeaderDto> { return this.http.put<ReportHeaderDto>(this.url(`/reports/headers/${id}`), h); }
  deleteHeader(id: string): Observable<void> { return this.http.delete<void>(this.url(`/reports/headers/${id}`)); }
}
