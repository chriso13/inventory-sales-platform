import { BranchService } from '../../../core/services/branch.service';
import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { AuthService } from '../../../core/services/auth.service';
import { I18nService } from '../../../core/services/i18n.service';
import { SalesService } from '../../../core/services/sales.service';
import { ToastService } from '../../../core/services/toast.service';
import { debounce } from '../../../core/services/debounce';
import { errorText } from '../../../core/services/error.util';
import { Paged, SaleStatus, SaleSummary } from '../../../core/models/models';
import { TranslatePipe } from '../../../core/pipes/translate.pipe';
import { DateTimePipe, MoneyPipe } from '../../../core/pipes/format.pipes';
import { Icon } from '../../../shared/icon/icon';
import { PageHeader } from '../../../shared/page-header/page-header';
import { Pagination } from '../../../shared/pagination/pagination';
import { StatusBadge } from '../../../shared/status-badge/status-badge';

export const SALE_STATUSES: SaleStatus[] = [
  'PENDING_STOCK', 'AWAITING_PAYMENT', 'AWAITING_CLEARANCE', 'PAID', 'COMPLETED', 'CANCELLED', 'STOCK_FAILED', 'EXPIRED', 'COMMIT_FAILED',
];

@Component({
  selector: 'app-sale-list',
  imports: [RouterLink, TranslatePipe, MoneyPipe, DateTimePipe, Icon, PageHeader, Pagination, StatusBadge],
  templateUrl: './sale-list.html',
  styleUrl: './sale-list.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SaleList {
  private readonly api = inject(SalesService);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nService);
  protected readonly auth = inject(AuthService);
  private readonly branches = inject(BranchService);

  /** Branch name, shown in the All branches view. */
  protected branchName(id: string | undefined): string {
    return this.branches.context()?.branches.find((b) => b.id === id)?.name ?? '';
  }

  protected readonly statuses = SALE_STATUSES;
  protected readonly data = signal<Paged<SaleSummary> | null>(null);
  protected readonly loading = signal(true);

  private q = '';
  private status = '';
  private from = '';
  private to = '';
  private page = 0;

  protected readonly onSearch = debounce((v: string) => { this.q = v.trim(); this.page = 0; this.load(); }, 300);

  constructor() { this.load(); }

  protected setStatus(v: string): void { this.status = v; this.page = 0; this.load(); }
  protected setFrom(v: string): void { this.from = v; this.page = 0; this.load(); }
  protected setTo(v: string): void { this.to = v; this.page = 0; this.load(); }
  protected goTo(p: number): void { this.page = p; this.load(); }

  private load(): void {
    this.loading.set(true);
    const from = this.from ? new Date(`${this.from}T00:00:00`).toISOString() : '';
    const to = this.to ? new Date(`${this.to}T23:59:59`).toISOString() : '';
    this.api.search({ q: this.q, status: this.status, from, to, page: this.page, size: 20 }).subscribe({
      next: (d) => { this.data.set(d); this.loading.set(false); },
      error: (e: unknown) => { this.loading.set(false); this.toast.error(errorText(e, this.i18n)); },
    });
  }
}
