import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { CreditService } from '../../../core/services/credit.service';
import { I18nService } from '../../../core/services/i18n.service';
import { ToastService } from '../../../core/services/toast.service';
import { errorText } from '../../../core/services/error.util';
import { CreditDashboard as Dash, CreditDashRow } from '../../../core/models/models';
import { TranslatePipe } from '../../../core/pipes/translate.pipe';
import { MoneyPipe, NumberPipe } from '../../../core/pipes/format.pipes';
import { Can } from '../../../shared/can/can';
import { Icon } from '../../../shared/icon/icon';
import { PageHeader } from '../../../shared/page-header/page-header';
import { StatusBadge } from '../../../shared/status-badge/status-badge';

export type DashTab = 'withBalance' | 'nearLimit' | 'suspended' | 'fullyRepaid';

@Component({
  selector: 'app-credit-dashboard',
  imports: [RouterLink, TranslatePipe, MoneyPipe, NumberPipe, Can, Icon, PageHeader, StatusBadge],
  templateUrl: './credit-dashboard.html',
  styleUrl: './credit-dashboard.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CreditDashboard {
  private readonly api = inject(CreditService);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nService);

  protected readonly data = signal<Dash | null>(null);
  protected readonly loading = signal(true);
  protected readonly tab = signal<DashTab>('withBalance');
  protected readonly tabs: DashTab[] = ['withBalance', 'nearLimit', 'suspended', 'fullyRepaid'];

  protected readonly rows = computed<CreditDashRow[]>(() => {
    const d = this.data();
    return d ? d[this.tab()] : [];
  });

  constructor() { this.load(); }

  protected count(t: DashTab): number {
    const d = this.data();
    if (!d) { return 0; }
    switch (t) {
      case 'withBalance': return d.customersWithBalance;
      case 'nearLimit': return d.customersNearLimit;
      case 'suspended': return d.suspendedAccounts;
      default: return d.customersFullyRepaid;
    }
  }

  protected load(): void {
    this.loading.set(true);
    this.api.dashboard().subscribe({
      next: (d) => { this.data.set(d); this.loading.set(false); },
      error: (e: unknown) => { this.loading.set(false); this.toast.error(errorText(e, this.i18n)); },
    });
  }
}
