import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { CustomerService } from '../../../core/services/customer.service';
import { I18nService } from '../../../core/services/i18n.service';
import { ToastService } from '../../../core/services/toast.service';
import { debounce } from '../../../core/services/debounce';
import { errorText } from '../../../core/services/error.util';
import { CustomerDto, Paged } from '../../../core/models/models';
import { TranslatePipe } from '../../../core/pipes/translate.pipe';
import { DateTimePipe, MoneyPipe, NumberPipe } from '../../../core/pipes/format.pipes';
import { Can } from '../../../shared/can/can';
import { Icon } from '../../../shared/icon/icon';
import { PageHeader } from '../../../shared/page-header/page-header';
import { Pagination } from '../../../shared/pagination/pagination';
import { StatusBadge } from '../../../shared/status-badge/status-badge';

@Component({
  selector: 'app-customer-list',
  imports: [RouterLink, TranslatePipe, MoneyPipe, NumberPipe, DateTimePipe, Can, Icon, PageHeader, Pagination, StatusBadge],
  templateUrl: './customer-list.html',
  styleUrl: './customer-list.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CustomerList {
  private readonly api = inject(CustomerService);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nService);

  protected readonly data = signal<Paged<CustomerDto> | null>(null);
  protected readonly loading = signal(true);

  private q = '';
  private active = '';
  private page = 0;

  protected readonly onSearch = debounce((v: string) => { this.q = v.trim(); this.page = 0; this.load(); }, 300);

  constructor() { this.load(); }

  protected setActive(v: string): void { this.active = v; this.page = 0; this.load(); }
  protected goTo(p: number): void { this.page = p; this.load(); }

  protected toggle(c: CustomerDto): void {
    this.api.setActive(c.id, !c.active).subscribe({
      next: () => { this.toast.success(this.i18n.t('common.saved')); this.load(); },
      error: (e: unknown) => this.toast.error(errorText(e, this.i18n)),
    });
  }

  private load(): void {
    this.loading.set(true);
    const active = this.active === '' ? undefined : this.active === 'true';
    this.api.search({ q: this.q, active, page: this.page, size: 20 }).subscribe({
      next: (d) => { this.data.set(d); this.loading.set(false); },
      error: (e: unknown) => { this.loading.set(false); this.toast.error(errorText(e, this.i18n)); },
    });
  }
}
