import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { AuditService } from '../../../core/services/audit.service';
import { I18nService } from '../../../core/services/i18n.service';
import { ToastService } from '../../../core/services/toast.service';
import { errorText } from '../../../core/services/error.util';
import { saveBlob } from '../../../core/services/download.util';
import { AuditFormat, AuditMeta, AuditReportDef, AuditReportRun } from '../../../core/models/models';
import { DateTimePipe } from '../../../core/pipes/format.pipes';
import { TranslatePipe } from '../../../core/pipes/translate.pipe';

/** Saved exports that run on their own. Each run keeps its file here to download. */
@Component({
  selector: 'app-audit-reports',
  imports: [TranslatePipe, DateTimePipe],
  templateUrl: './audit-reports.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AuditReports {
  private readonly api = inject(AuditService);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nService);

  protected readonly defs = signal<AuditReportDef[]>([]);
  protected readonly meta = signal<AuditMeta | null>(null);
  protected readonly loading = signal(true);
  protected readonly busy = signal(false);
  protected readonly adding = signal(false);
  protected readonly openId = signal<number | null>(null);
  protected readonly runs = signal<AuditReportRun[]>([]);

  protected readonly formats: AuditFormat[] = ['XLSX', 'PDF', 'CSV'];
  protected readonly frequencies = ['DAILY', 'WEEKLY', 'MONTHLY'];

  private draft = { name: '', frequency: 'WEEKLY', format: 'XLSX', module: '', outcome: '', q: '' };

  constructor() {
    this.api.meta().subscribe({ next: (m) => this.meta.set(m), error: () => undefined });
    this.load();
  }

  protected load(): void {
    this.api.reports().subscribe({
      next: (d) => { this.defs.set(d); this.loading.set(false); },
      error: (e: unknown) => { this.loading.set(false); this.toast.error(errorText(e, this.i18n)); },
    });
  }

  protected edit(key: 'name' | 'frequency' | 'format' | 'module' | 'outcome' | 'q', value: string): void {
    this.draft = { ...this.draft, [key]: value };
  }

  protected canSave(): boolean { return this.draft.name.trim().length > 0; }

  protected save(): void {
    if (!this.canSave()) { return; }
    this.busy.set(true);
    this.api.createReport({
      name: this.draft.name.trim(), frequency: this.draft.frequency, format: this.draft.format,
      module: this.draft.module || undefined, outcome: this.draft.outcome || undefined, q: this.draft.q.trim() || undefined,
    }).subscribe({
      next: () => { this.busy.set(false); this.adding.set(false); this.draft = { ...this.draft, name: '', q: '' }; this.load(); },
      error: (e: unknown) => { this.busy.set(false); this.toast.error(errorText(e, this.i18n)); },
    });
  }

  protected toggle(d: AuditReportDef): void {
    this.api.setReportActive(d.id, !d.active).subscribe({
      next: () => this.load(),
      error: (e: unknown) => this.toast.error(errorText(e, this.i18n)),
    });
  }

  protected remove(d: AuditReportDef): void {
    if (!confirm(this.i18n.t('audit.reports.confirmDelete', { name: d.name }))) { return; }
    this.api.deleteReport(d.id).subscribe({
      next: () => { if (this.openId() === d.id) { this.openId.set(null); } this.load(); },
      error: (e: unknown) => this.toast.error(errorText(e, this.i18n)),
    });
  }

  protected runNow(d: AuditReportDef): void {
    this.busy.set(true);
    this.api.runReport(d.id).subscribe({
      next: (r) => {
        this.busy.set(false);
        if (r.status === 'FAILED') { this.toast.error(r.error ?? this.i18n.t('audit.reports.failed')); }
        this.load();
        this.showRuns(d, true);
      },
      error: (e: unknown) => { this.busy.set(false); this.toast.error(errorText(e, this.i18n)); },
    });
  }

  protected showRuns(d: AuditReportDef, keepOpen = false): void {
    if (!keepOpen && this.openId() === d.id) { this.openId.set(null); return; }
    this.openId.set(d.id);
    this.api.reportRuns(d.id).subscribe({
      next: (r) => this.runs.set(r),
      error: (e: unknown) => this.toast.error(errorText(e, this.i18n)),
    });
  }

  protected download(r: AuditReportRun): void {
    this.api.downloadRun(r.id).subscribe({
      next: (blob) => saveBlob(blob, r.fileName ?? `audit-report-${r.id}`),
      error: (e: unknown) => this.toast.error(errorText(e, this.i18n)),
    });
  }

  protected size(bytes: number): string {
    return bytes < 1024 ? `${bytes} B` : bytes < 1048576 ? `${(bytes / 1024).toFixed(1)} KB` : `${(bytes / 1048576).toFixed(1)} MB`;
  }
}
