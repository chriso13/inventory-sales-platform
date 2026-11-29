import { ChangeDetectionStrategy, Component, inject, signal, viewChild } from '@angular/core';
import { AuthService } from '../../../core/services/auth.service';
import { AuditService } from '../../../core/services/audit.service';
import { I18nService } from '../../../core/services/i18n.service';
import { ToastService } from '../../../core/services/toast.service';
import { debounce } from '../../../core/services/debounce';
import { errorText } from '../../../core/services/error.util';
import { AuditCheckpoint, AuditFilter, AuditFormat, AuditMeta, AuditRecord, AuditVerifyResult, Paged } from '../../../core/models/models';
import { DateTimePipe } from '../../../core/pipes/format.pipes';
import { TranslatePipe } from '../../../core/pipes/translate.pipe';
import { Icon } from '../../../shared/icon/icon';
import { Modal } from '../../../shared/modal/modal';
import { PageHeader } from '../../../shared/page-header/page-header';
import { Pagination } from '../../../shared/pagination/pagination';
import { AuditAlerts } from '../audit-alerts/audit-alerts';
import { AuditDashboardView } from '../audit-dashboard/audit-dashboard';
import { AuditReports } from '../audit-reports/audit-reports';
import { AuditRuns } from '../audit-runs/audit-runs';
import { AuditSettingsView } from '../audit-settings/audit-settings';
import { saveBlob } from '../../../core/services/download.util';

interface Change { field: string; before: string; after: string; }

/** The audit trail: search, one line in full with the lines around it, and the integrity check. */
@Component({
  selector: 'app-audit-log',
  imports: [TranslatePipe, DateTimePipe, Icon, Modal, PageHeader, Pagination, AuditDashboardView, AuditAlerts, AuditReports, AuditRuns, AuditSettingsView],
  templateUrl: './audit-log.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AuditLog {
  private readonly api = inject(AuditService);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nService);
  protected readonly auth = inject(AuthService);

  protected readonly tab = signal<'records' | 'dashboard' | 'alerts' | 'reports' | 'settings' | 'integrity'>('records');
  protected readonly data = signal<Paged<AuditRecord> | null>(null);
  protected readonly meta = signal<AuditMeta | null>(null);
  protected readonly loading = signal(true);
  protected readonly detail = signal<AuditRecord | null>(null);
  protected readonly related = signal<AuditRecord[]>([]);
  protected readonly changes = signal<Change[]>([]);

  protected readonly result = signal<AuditVerifyResult | null>(null);
  protected readonly checkpoints = signal<AuditCheckpoint[]>([]);
  protected readonly busy = signal(false);
  protected readonly exporting = signal(false);
  private readonly runs = viewChild(AuditRuns);

  private filter: AuditFilter = { page: 0, size: 25 };

  protected readonly onSearch = debounce((v: string) => this.set('q', v.trim()), 300);

  constructor() {
    this.api.meta().subscribe({ next: (m) => this.meta.set(m), error: () => undefined });
    this.load();
  }

  protected setTab(t: 'records' | 'dashboard' | 'alerts' | 'reports' | 'settings' | 'integrity'): void {
    this.tab.set(t);
    if (t === 'integrity' && this.checkpoints().length === 0) { this.loadCheckpoints(); }
  }

  protected set(key: 'module' | 'action' | 'outcome' | 'sensitivity' | 'q', value: string): void {
    this.filter = { ...this.filter, [key]: value || undefined, page: 0 };
    this.load();
  }
  /** A day picked in the filter: from = start of that day, to = end of that day (local time). */
  protected setDate(key: 'from' | 'to', value: string): void {
    let iso: string | undefined;
    if (value) {
      const d = new Date(`${value}T00:00:00`);
      if (key === 'to') { d.setDate(d.getDate() + 1); }
      iso = d.toISOString();
    }
    this.filter = { ...this.filter, [key]: iso, page: 0 };
    this.load();
  }
  protected goTo(p: number): void { this.filter = { ...this.filter, page: p }; this.load(); }

  protected load(): void {
    this.loading.set(true);
    this.api.records(this.filter).subscribe({
      next: (d) => { this.data.set(d); this.loading.set(false); },
      error: (e: unknown) => { this.loading.set(false); this.toast.error(errorText(e, this.i18n)); },
    });
  }

  protected badge(r: AuditRecord): string {
    if (r.outcome === 'FAILURE') { return 'badge-danger'; }
    if (r.outcome === 'DENIED') { return 'badge-warning'; }
    return r.sensitivity === 'SECURITY' ? 'badge-info' : 'badge-success';
  }

  protected open(r: AuditRecord): void {
    this.detail.set(null);
    this.related.set([]);
    this.api.related(r.id).subscribe({
      next: (x) => { this.detail.set(x.record); this.related.set(x.related); this.changes.set(this.diff(x.record)); },
      error: (e: unknown) => this.toast.error(errorText(e, this.i18n)),
    });
  }

  protected close(): void { this.detail.set(null); }

  private diff(r: AuditRecord): Change[] {
    const before = r.before ?? {};
    const after = r.after ?? {};
    const keys = [...new Set([...Object.keys(before), ...Object.keys(after)])];
    return keys
      .map((k) => ({ field: k, before: this.show(before[k]), after: this.show(after[k]) }))
      .filter((c) => c.before !== c.after);
  }

  private show(v: unknown): string {
    if (v === null || v === undefined) { return '—'; }
    return typeof v === 'object' ? JSON.stringify(v) : String(v);
  }

  // ---- export: the search as it is on screen (all pages), as a file ----
  protected exportAs(format: string): void {
    if (!format) { return; }
    this.exporting.set(true);
    this.api.export(this.filter, format as AuditFormat).subscribe({
      next: (blob) => {
        this.exporting.set(false);
        saveBlob(blob, `audit-trail.${format.toLowerCase()}`);
      },
      error: (e: unknown) => { this.exporting.set(false); this.toast.error(errorText(e, this.i18n)); },
    });
  }

  // ---- integrity ----
  protected verify(): void {
    this.busy.set(true);
    this.api.verify().subscribe({
      next: (r) => { this.result.set(r); this.busy.set(false); this.runs()?.reload(); },
      error: (e: unknown) => { this.busy.set(false); this.toast.error(errorText(e, this.i18n)); },
    });
  }

  protected seal(): void {
    this.busy.set(true);
    this.api.seal().subscribe({
      next: () => { this.busy.set(false); this.loadCheckpoints(); },
      error: (e: unknown) => { this.busy.set(false); this.toast.error(errorText(e, this.i18n)); },
    });
  }

  private loadCheckpoints(): void {
    this.api.checkpoints().subscribe({
      next: (c) => this.checkpoints.set(c),
      error: (e: unknown) => this.toast.error(errorText(e, this.i18n)),
    });
  }

  protected shortHash(h: string | null): string { return h ? `${h.slice(0, 12)}…` : '—'; }
}
