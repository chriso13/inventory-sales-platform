import { Injectable } from '@angular/core';
import { Observable, map } from 'rxjs';
import { AuditAlert, AuditArchive, AuditCheckpoint, AuditDashboard, AuditFormat, AuditReportDef, AuditReportRequest, AuditReportRun, AuditSettings, AuditVerificationRun, AuditFilter, AuditMeta, AuditRecord, AuditRelated, AuditVerifyResult, Paged, PageResponse } from '../models/models';
import { ApiBase } from './api.base';
import { params, toPaged } from './api.util';

/** Read-only view of the audit trail. There is no call that changes or deletes an audit line. */
@Injectable({ providedIn: 'root' })
export class AuditService extends ApiBase {
  meta(): Observable<AuditMeta> { return this.http.get<AuditMeta>(this.url('/audit/meta')); }
  records(f: AuditFilter): Observable<Paged<AuditRecord>> {
    return this.http.get<PageResponse<AuditRecord>>(this.url('/audit/records'), { params: params({ ...f }) }).pipe(map(toPaged));
  }
  related(id: string): Observable<AuditRelated> { return this.http.get<AuditRelated>(this.url(`/audit/records/${id}/related`)); }
  record(id: string): Observable<AuditRecord> { return this.http.get<AuditRecord>(this.url(`/audit/records/${id}`)); }
  verify(): Observable<AuditVerifyResult> { return this.http.get<AuditVerifyResult>(this.url('/audit/integrity/verify')); }
  checkpoints(): Observable<AuditCheckpoint[]> { return this.http.get<AuditCheckpoint[]>(this.url('/audit/integrity/checkpoints')); }
  seal(): Observable<AuditCheckpoint | null> { return this.http.post<AuditCheckpoint | null>(this.url('/audit/integrity/checkpoints'), {}); }
  dashboard(days: number): Observable<AuditDashboard> { return this.http.get<AuditDashboard>(this.url('/audit/dashboard'), { params: params({ days }) }); }
  alerts(status: string, page: number): Observable<Paged<AuditAlert>> {
    return this.http.get<PageResponse<AuditAlert>>(this.url('/audit/alerts'), { params: params({ status, page, size: 20 }) }).pipe(map(toPaged));
  }
  acknowledge(id: number, note?: string): Observable<void> { return this.http.post<void>(this.url(`/audit/alerts/${id}/acknowledge`), { note: note ?? null }); }

  // ---- export (the same filters as the search; the file only holds what the caller may see)
  export(f: AuditFilter, format: AuditFormat): Observable<Blob> {
    const { page: _p, size: _s, ...filters } = f;
    const tz = Intl.DateTimeFormat().resolvedOptions().timeZone;
    return this.http.get(this.url('/audit/export'), { params: params({ ...filters, format, tz }), responseType: 'blob' });
  }

  // ---- saved reports
  reports(): Observable<AuditReportDef[]> { return this.http.get<AuditReportDef[]>(this.url('/audit/reports')); }
  createReport(r: AuditReportRequest): Observable<AuditReportDef> { return this.http.post<AuditReportDef>(this.url('/audit/reports'), r); }
  setReportActive(id: number, active: boolean): Observable<AuditReportDef> { return this.http.put<AuditReportDef>(this.url(`/audit/reports/${id}/active`), { active }); }
  deleteReport(id: number): Observable<void> { return this.http.delete<void>(this.url(`/audit/reports/${id}`)); }
  runReport(id: number): Observable<AuditReportRun> { return this.http.post<AuditReportRun>(this.url(`/audit/reports/${id}/run`), {}); }
  reportRuns(id: number): Observable<AuditReportRun[]> { return this.http.get<AuditReportRun[]>(this.url(`/audit/reports/${id}/runs`)); }
  downloadRun(runId: number): Observable<Blob> { return this.http.get(this.url(`/audit/reports/runs/${runId}/download`), { responseType: 'blob' }); }

  // ---- settings, archive, verification history
  settings(): Observable<AuditSettings> { return this.http.get<AuditSettings>(this.url('/audit/settings')); }
  saveSettings(archiveAfterMonths: number, nightlyVerify: boolean): Observable<AuditSettings> {
    return this.http.put<AuditSettings>(this.url('/audit/settings'), { archiveAfterMonths, nightlyVerify });
  }
  archives(): Observable<AuditArchive[]> { return this.http.get<AuditArchive[]>(this.url('/audit/archives')); }
  runArchive(month?: string): Observable<AuditArchive[]> {
    return this.http.post<AuditArchive[]>(this.url('/audit/archives/run'), {}, { params: params({ month }) });
  }
  downloadArchive(id: number): Observable<Blob> { return this.http.get(this.url(`/audit/archives/${id}/download`), { responseType: 'blob' }); }
  verificationRuns(): Observable<AuditVerificationRun[]> { return this.http.get<AuditVerificationRun[]>(this.url('/audit/integrity/runs')); }
}
