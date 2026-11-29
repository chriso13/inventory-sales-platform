import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { AuditService } from '../../../core/services/audit.service';
import { I18nService } from '../../../core/services/i18n.service';
import { ToastService } from '../../../core/services/toast.service';
import { errorText } from '../../../core/services/error.util';
import { AuditDashboard } from '../../../core/models/models';
import { DateTimePipe } from '../../../core/pipes/format.pipes';
import { TranslatePipe } from '../../../core/pipes/translate.pipe';

/** Counts for the last few days: activity per day and module, who did most, and what went wrong. */
@Component({
  selector: 'app-audit-dashboard',
  imports: [TranslatePipe, DateTimePipe],
  templateUrl: './audit-dashboard.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AuditDashboardView {
  private readonly api = inject(AuditService);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nService);

  protected readonly data = signal<AuditDashboard | null>(null);
  protected readonly loading = signal(true);
  protected readonly days = signal(7);

  constructor() { this.load(); }

  protected setDays(value: string): void { this.days.set(Number(value) || 7); this.load(); }

  protected load(): void {
    this.loading.set(true);
    this.api.dashboard(this.days()).subscribe({
      next: (d) => { this.data.set(d); this.loading.set(false); },
      error: (e: unknown) => { this.loading.set(false); this.toast.error(errorText(e, this.i18n)); },
    });
  }

  /** Bar length as a share of the biggest value, never below a sliver when there is something to show. */
  protected pct(value: number, max: number): number {
    if (value <= 0 || max <= 0) { return 0; }
    return Math.max(3, Math.round((value / max) * 100));
  }

  protected maxOf(values: number[]): number { return values.reduce((a, b) => Math.max(a, b), 0); }

  protected dayTotals(d: AuditDashboard): number[] { return d.byDay.map((x) => x.total); }

  protected shortDay(iso: string): string { return iso.slice(5); }
}
