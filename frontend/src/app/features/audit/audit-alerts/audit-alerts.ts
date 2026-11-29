import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { AuthService } from '../../../core/services/auth.service';
import { AuditService } from '../../../core/services/audit.service';
import { I18nService } from '../../../core/services/i18n.service';
import { ToastService } from '../../../core/services/toast.service';
import { errorText } from '../../../core/services/error.util';
import { AuditAlert, Paged } from '../../../core/models/models';
import { DateTimePipe } from '../../../core/pipes/format.pipes';
import { TranslatePipe } from '../../../core/pipes/translate.pipe';
import { Pagination } from '../../../shared/pagination/pagination';

/** Alerts raised from the audit trail. Acknowledging one marks it as looked at; it is never deleted. */
@Component({
  selector: 'app-audit-alerts',
  imports: [TranslatePipe, DateTimePipe, Pagination],
  templateUrl: './audit-alerts.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AuditAlerts {
  private readonly api = inject(AuditService);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nService);
  protected readonly auth = inject(AuthService);

  protected readonly data = signal<Paged<AuditAlert> | null>(null);
  protected readonly loading = signal(true);
  protected readonly status = signal('OPEN');
  private page = 0;

  constructor() { this.load(); }

  protected setStatus(value: string): void { this.status.set(value); this.page = 0; this.load(); }
  protected goTo(p: number): void { this.page = p; this.load(); }

  protected load(): void {
    this.loading.set(true);
    this.api.alerts(this.status(), this.page).subscribe({
      next: (d) => { this.data.set(d); this.loading.set(false); },
      error: (e: unknown) => { this.loading.set(false); this.toast.error(errorText(e, this.i18n)); },
    });
  }

  protected ack(a: AuditAlert): void {
    this.api.acknowledge(a.id).subscribe({
      next: () => this.load(),
      error: (e: unknown) => this.toast.error(errorText(e, this.i18n)),
    });
  }

  protected badge(a: AuditAlert): string {
    if (a.severity === 'CRITICAL') { return 'badge-danger'; }
    return a.severity === 'WARNING' ? 'badge-warning' : 'badge-info';
  }
}
