import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { I18nService } from '../../../core/services/i18n.service';
import { InventoryService } from '../../../core/services/inventory.service';
import { ToastService } from '../../../core/services/toast.service';
import { errorText } from '../../../core/services/error.util';
import { MovementDto, Paged } from '../../../core/models/models';
import { TranslatePipe } from '../../../core/pipes/translate.pipe';
import { DateTimePipe, MoneyPipe } from '../../../core/pipes/format.pipes';
import { Icon } from '../../../shared/icon/icon';
import { PageHeader } from '../../../shared/page-header/page-header';
import { Pagination } from '../../../shared/pagination/pagination';

@Component({
  selector: 'app-movement-list',
  imports: [RouterLink, TranslatePipe, DateTimePipe, MoneyPipe, Icon, PageHeader, Pagination],
  templateUrl: './movement-list.html',
  styleUrl: './movement-list.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class MovementList {
  private readonly api = inject(InventoryService);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nService);

  protected readonly types = ['STOCK_IN', 'STOCK_OUT', 'ADJUSTMENT', 'SALE', 'RETURN', 'TRANSFER_OUT', 'TRANSFER_IN',
    'CASE_STOCK_IN', 'CASE_ADJUSTMENT', 'CONVERSION_OUT', 'CONVERSION_IN'];
  protected readonly data = signal<Paged<MovementDto> | null>(null);
  protected readonly loading = signal(true);

  private type = '';
  private from = '';
  private to = '';
  private page = 0;

  constructor() { this.load(); }

  protected setType(v: string): void { this.type = v; this.page = 0; this.load(); }
  protected setFrom(v: string): void { this.from = v; this.page = 0; this.load(); }
  protected setTo(v: string): void { this.to = v; this.page = 0; this.load(); }
  protected goTo(p: number): void { this.page = p; this.load(); }

  private load(): void {
    this.loading.set(true);
    const from = this.from ? new Date(`${this.from}T00:00:00`).toISOString() : '';
    const to = this.to ? new Date(`${this.to}T23:59:59`).toISOString() : '';
    this.api.movements({ type: this.type, from, to, page: this.page, size: 25 }).subscribe({
      next: (d) => { this.data.set(d); this.loading.set(false); },
      error: (e: unknown) => { this.loading.set(false); this.toast.error(errorText(e, this.i18n)); },
    });
  }
}
