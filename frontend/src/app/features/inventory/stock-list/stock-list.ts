import { Observable } from 'rxjs';
import { ChangeDetectionStrategy, Component, OnInit, inject, input, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { AuthService } from '../../../core/services/auth.service';
import { BranchService } from '../../../core/services/branch.service';
import { I18nService } from '../../../core/services/i18n.service';
import { InventoryService } from '../../../core/services/inventory.service';
import { ToastService } from '../../../core/services/toast.service';
import { debounce } from '../../../core/services/debounce';
import { errorText } from '../../../core/services/error.util';
import { Paged, StockItemDto } from '../../../core/models/models';
import { TranslatePipe } from '../../../core/pipes/translate.pipe';
import { MoneyPipe, NumberPipe } from '../../../core/pipes/format.pipes';
import { Can } from '../../../shared/can/can';
import { Icon } from '../../../shared/icon/icon';
import { Modal } from '../../../shared/modal/modal';
import { PageHeader } from '../../../shared/page-header/page-header';
import { Pagination } from '../../../shared/pagination/pagination';
import { StatusBadge } from '../../../shared/status-badge/status-badge';

type ActionType = 'in' | 'out' | 'adjust' | 'min' | 'caseIn' | 'caseAdjust';

@Component({
  selector: 'app-stock-list',
  imports: [ReactiveFormsModule, RouterLink, TranslatePipe, MoneyPipe, NumberPipe, Can, Icon, Modal, PageHeader, Pagination, StatusBadge],
  templateUrl: './stock-list.html',
  styleUrl: './stock-list.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class StockList implements OnInit {
  /** Query params from the dashboard links (?low=1 or ?out=1). */
  readonly low = input<string>();
  readonly out = input<string>();

  private readonly api = inject(InventoryService);
  private readonly fb = inject(FormBuilder);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nService);
  protected readonly auth = inject(AuthService);
  private readonly branches = inject(BranchService);

  protected readonly data = signal<Paged<StockItemDto> | null>(null);
  protected readonly loading = signal(true);
  protected readonly filter = signal<'all' | 'low' | 'out'>('all');
  protected readonly action = signal<{ type: ActionType; item: StockItemDto } | null>(null);
  protected readonly busy = signal(false);
  protected readonly error = signal('');

  private q = '';
  private page = 0;

  protected readonly onSearch = debounce((v: string) => { this.q = v.trim(); this.page = 0; this.load(); }, 300);

  protected readonly form = this.fb.nonNullable.group({
    quantity: [1, [Validators.required, Validators.min(0)]],
    unitCost: [0, [Validators.min(0)]],
    reference: [''],
    reason: [''],
  });

  ngOnInit(): void {
    if (this.out()) { this.filter.set('out'); } else if (this.low()) { this.filter.set('low'); }
    this.load();
  }

  protected setFilter(f: 'all' | 'low' | 'out'): void { this.filter.set(f); this.page = 0; this.load(); }
  protected goTo(p: number): void { this.page = p; this.load(); }

  protected open(type: ActionType, item: StockItemDto): void {
    this.error.set('');
    this.action.set({ type, item });
    this.form.reset({
      quantity: type === 'adjust' ? item.quantityOnHand : type === 'caseAdjust' ? item.caseOnHand : type === 'min' ? item.minStockLevel : 1,
      unitCost: (type === 'caseIn' ? item.caseAverageCost : item.averageCost) ?? 0, reference: '', reason: '',
    });
  }

  /** Branch name for the All branches view. */
  protected branchName(id: string): string {
    return this.branches.context()?.branches.find((b) => b.id === id)?.name ?? id;
  }

  protected submit(): void {
    const a = this.action();
    if (!a) { return; }
    const v = this.form.getRawValue();
    const qty = Number(v.quantity);
    if (this.form.controls.quantity.invalid || !Number.isInteger(qty)) { this.form.markAllAsTouched(); return; }
    if ((a.type === 'adjust' || a.type === 'caseAdjust') && !v.reason.trim()) { this.form.controls.reason.markAsTouched(); this.error.set(this.i18n.t('inventory.reasonRequired')); return; }
    const id = a.item.productId;
    const call: Observable<unknown> = a.type === 'in'
      ? this.api.stockIn({ productId: id, quantity: qty, unitCost: Number(v.unitCost), reference: v.reference.trim() || null })
      : a.type === 'out'
        ? this.api.stockOut({ productId: id, quantity: qty, reference: v.reference.trim() || null, reason: v.reason.trim() || null })
        : a.type === 'adjust'
          ? this.api.adjust({ productId: id, newQuantity: qty, reason: v.reason.trim() })
          : a.type === 'caseIn'
            ? this.api.caseStockIn({ productId: id, cases: qty, caseCost: Number(v.unitCost), reference: v.reference.trim() || null })
            : a.type === 'caseAdjust'
              ? this.api.caseAdjust({ productId: id, newCases: qty, reason: v.reason.trim() })
              : this.api.setMinLevel(id, qty);
    this.busy.set(true);
    this.error.set('');
    call.subscribe({
      next: () => { this.busy.set(false); this.action.set(null); this.toast.success(this.i18n.t('common.saved')); this.load(); },
      error: (e: unknown) => { this.busy.set(false); this.error.set(errorText(e, this.i18n)); },
    });
  }

  private load(): void {
    this.loading.set(true);
    const f = this.filter();
    this.api.items({ q: this.q, lowStock: f === 'low', outOfStock: f === 'out', page: this.page, size: 20 }).subscribe({
      next: (d) => { this.data.set(d); this.loading.set(false); },
      error: (e: unknown) => { this.loading.set(false); this.toast.error(errorText(e, this.i18n)); },
    });
  }
}
