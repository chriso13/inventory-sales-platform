import { ChangeDetectionStrategy, Component, DestroyRef, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { AuthService } from '../../../core/services/auth.service';
import { I18nService } from '../../../core/services/i18n.service';
import { ReportService } from '../../../core/services/report.service';
import { ToastService } from '../../../core/services/toast.service';
import { errorText } from '../../../core/services/error.util';
import { Paged, ReportDto, ReportFile, ReportHeaderDto, ReportType } from '../../../core/models/models';
import { TranslatePipe } from '../../../core/pipes/translate.pipe';
import { DateTimePipe } from '../../../core/pipes/format.pipes';
import { Icon } from '../../../shared/icon/icon';
import { Modal } from '../../../shared/modal/modal';
import { PageHeader } from '../../../shared/page-header/page-header';
import { Pagination } from '../../../shared/pagination/pagination';
import { StatusBadge } from '../../../shared/status-badge/status-badge';

@Component({
  selector: 'app-report-list',
  imports: [ReactiveFormsModule, RouterLink, TranslatePipe, DateTimePipe, Icon, Modal, PageHeader, Pagination, StatusBadge],
  templateUrl: './report-list.html',
  styleUrl: './report-list.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ReportList {
  private readonly api = inject(ReportService);
  private readonly fb = inject(FormBuilder);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nService);
  protected readonly auth = inject(AuthService);

  protected readonly types: ReportType[] = ['WEEKLY', 'MONTHLY', 'ANNUAL', 'CUSTOM'];
  protected readonly data = signal<Paged<ReportDto> | null>(null);
  protected readonly loading = signal(true);
  protected readonly generateOpen = signal(false);
  protected readonly detail = signal<ReportDto | null>(null);
  protected readonly busy = signal(false);
  protected readonly error = signal('');
  protected readonly headers = signal<ReportHeaderDto[]>([]);

  private type = '';
  private page = 0;

  protected readonly form = this.fb.nonNullable.group({
    type: ['WEEKLY' as ReportType],
    referenceDate: [''],
    startDate: [''],
    endDate: [''],
    language: [this.i18n.lang()],
    headerId: [''],
  });

  constructor() {
    this.load();
    const timer = setInterval(() => {
      if (this.data()?.items.some((r) => r.status === 'GENERATING')) { this.load(true); }
    }, 4000);
    inject(DestroyRef).onDestroy(() => clearInterval(timer));
  }

  protected setType(v: string): void { this.type = v; this.page = 0; this.load(); }
  protected goTo(p: number): void { this.page = p; this.load(); }

  protected openGenerate(): void {
    this.error.set('');
    this.form.reset({ type: 'WEEKLY', referenceDate: '', startDate: '', endDate: '', language: this.i18n.lang(), headerId: '' });
    this.generateOpen.set(true);
    this.api.headers().subscribe({ next: (h) => this.headers.set(h), error: () => this.headers.set([]) });
  }

  protected generate(): void {
    const v = this.form.getRawValue();
    if (v.type === 'CUSTOM' && (!v.startDate || !v.endDate)) { this.error.set(this.i18n.t('reports.datesRequired')); return; }
    this.busy.set(true);
    this.error.set('');
    this.api.generate({
      type: v.type,
      referenceDate: v.type !== 'CUSTOM' && v.referenceDate ? v.referenceDate : null,
      startDate: v.type === 'CUSTOM' ? v.startDate : null,
      endDate: v.type === 'CUSTOM' ? v.endDate : null,
      language: v.language,
      headerId: v.headerId || null,
    }).subscribe({
      next: () => { this.busy.set(false); this.generateOpen.set(false); this.toast.success(this.i18n.t('reports.started')); this.load(); },
      error: (e: unknown) => { this.busy.set(false); this.error.set(errorText(e, this.i18n)); },
    });
  }

  protected download(r: ReportDto, f: ReportFile): void {
    this.api.download(r.id, f.format).subscribe({
      next: (blob) => {
        const url = URL.createObjectURL(blob);
        const a = document.createElement('a');
        a.href = url;
        a.download = f.filename;
        document.body.appendChild(a);
        a.click();
        a.remove();
        setTimeout(() => URL.revokeObjectURL(url), 5000);
      },
      error: (e: unknown) => this.toast.error(errorText(e, this.i18n)),
    });
  }

  /** What "no choice" means in the header list: the default header when one exists, else no header. */
  protected defaultHeaderName(): string | null { return this.headers().find((h) => h.isDefault)?.name ?? null; }

  protected summary(r: ReportDto): { key: string; value: string }[] {
    return Object.entries(r.summary).map(([key, value]) => ({ key, value }));
  }

  protected size(bytes: number): string {
    return bytes < 1024 * 1024 ? `${Math.max(1, Math.round(bytes / 1024))} KB` : `${(bytes / 1024 / 1024).toFixed(1)} MB`;
  }

  private load(silent = false): void {
    if (!silent) { this.loading.set(true); }
    this.api.list({ type: this.type, page: this.page, size: 15 }).subscribe({
      next: (d) => { this.data.set(d); this.loading.set(false); },
      error: (e: unknown) => { this.loading.set(false); this.toast.error(errorText(e, this.i18n)); },
    });
  }
}
