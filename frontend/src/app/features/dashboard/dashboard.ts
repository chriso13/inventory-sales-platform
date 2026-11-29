import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { AuthService } from '../../core/services/auth.service';
import { InventoryService } from '../../core/services/inventory.service';
import { SalesService } from '../../core/services/sales.service';
import { InventoryDashboard, SaleSummary } from '../../core/models/models';
import { TranslatePipe } from '../../core/pipes/translate.pipe';
import { DateTimePipe, MoneyPipe, NumberPipe } from '../../core/pipes/format.pipes';
import { I18nService } from '../../core/services/i18n.service';
import { PageHeader } from '../../shared/page-header/page-header';
import { StatusBadge } from '../../shared/status-badge/status-badge';
import { Icon } from '../../shared/icon/icon';

interface DayBar { label: string; total: number; height: number; }

@Component({
  selector: 'app-dashboard',
  imports: [RouterLink, TranslatePipe, MoneyPipe, NumberPipe, DateTimePipe, PageHeader, StatusBadge, Icon],
  templateUrl: './dashboard.html',
  styleUrl: './dashboard.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class Dashboard {
  protected readonly auth = inject(AuthService);
  private readonly inventory = inject(InventoryService);
  private readonly sales = inject(SalesService);
  private readonly i18n = inject(I18nService);

  protected readonly stock = signal<InventoryDashboard | null>(null);
  protected readonly recent = signal<SaleSummary[]>([]);
  protected readonly week = signal<SaleSummary[]>([]);
  protected readonly loading = signal(true);

  protected readonly canStock = this.auth.has('INVENTORY_VIEW');
  protected readonly canSales = this.auth.has('SALE_VIEW');

  protected readonly todayTotal = computed(() => {
    const start = new Date(); start.setHours(0, 0, 0, 0);
    return this.week().filter((s) => this.counts(s) && new Date(s.createdAt) >= start).reduce((a, s) => a + s.total, 0);
  });
  protected readonly todayCount = computed(() => {
    const start = new Date(); start.setHours(0, 0, 0, 0);
    return this.week().filter((s) => this.counts(s) && new Date(s.createdAt) >= start).length;
  });
  protected readonly weekTotal = computed(() => this.week().filter((s) => this.counts(s)).reduce((a, s) => a + s.total, 0));

  protected readonly bars = computed<DayBar[]>(() => {
    const days: { date: Date; total: number }[] = [];
    for (let i = 6; i >= 0; i--) {
      const d = new Date(); d.setHours(0, 0, 0, 0); d.setDate(d.getDate() - i);
      days.push({ date: d, total: 0 });
    }
    for (const s of this.week()) {
      if (!this.counts(s)) { continue; }
      const d = new Date(s.createdAt); d.setHours(0, 0, 0, 0);
      const slot = days.find((x) => x.date.getTime() === d.getTime());
      if (slot) { slot.total += s.total; }
    }
    const max = Math.max(1, ...days.map((d) => d.total));
    return days.map((d) => ({
      label: new Intl.DateTimeFormat(this.i18n.lang(), { weekday: 'short' }).format(d.date),
      total: d.total,
      height: Math.round((d.total / max) * 100),
    }));
  });

  constructor() {
    let pending = 0;
    const done = () => { if (--pending <= 0) { this.loading.set(false); } };
    if (this.canStock) {
      pending++;
      this.inventory.dashboard().subscribe({ next: (d) => { this.stock.set(d); done(); }, error: () => done() });
    }
    if (this.canSales) {
      pending++;
      const from = new Date(); from.setHours(0, 0, 0, 0); from.setDate(from.getDate() - 6);
      this.sales.search({ from: from.toISOString(), size: 200 }).subscribe({
        next: (p) => { this.week.set(p.items); this.recent.set(p.items.slice(0, 6)); done(); },
        error: () => done(),
      });
    }
    if (pending === 0) { this.loading.set(false); }
  }

  /** Sales that brought money in. */
  private counts(s: SaleSummary): boolean { return s.status === 'COMPLETED' || s.status === 'PAID'; }
}
