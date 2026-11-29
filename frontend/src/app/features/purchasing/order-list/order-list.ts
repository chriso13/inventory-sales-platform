import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule } from '@angular/forms';
import { AuthService } from '../../../core/services/auth.service';
import { BranchService } from '../../../core/services/branch.service';
import { I18nService } from '../../../core/services/i18n.service';
import { ProductService } from '../../../core/services/product.service';
import { PurchasingService } from '../../../core/services/purchasing.service';
import { ToastService } from '../../../core/services/toast.service';
import { errorText } from '../../../core/services/error.util';
import { OrderableProduct, Paged, PoPolicy, PoStatus, PurchaseOrderDto, PurchaseOrderSummary, SupplierDto } from '../../../core/models/models';
import { TranslatePipe } from '../../../core/pipes/translate.pipe';
import { DateTimePipe } from '../../../core/pipes/format.pipes';
import { Can } from '../../../shared/can/can';
import { Icon } from '../../../shared/icon/icon';
import { Modal } from '../../../shared/modal/modal';
import { PageHeader } from '../../../shared/page-header/page-header';
import { Pagination } from '../../../shared/pagination/pagination';

interface DraftLine { productId: string; quantity: number; unitCost: number | null; }

const STATUSES: PoStatus[] = ['DRAFT', 'PENDING_APPROVAL', 'APPROVED', 'PARTIALLY_RECEIVED', 'RECEIVED', 'CLOSED', 'REJECTED', 'CANCELLED'];

/** Purchase orders of the working branch: draft, submit, approve, receive. */
@Component({
  selector: 'app-order-list',
  imports: [ReactiveFormsModule, TranslatePipe, DateTimePipe, Can, Icon, Modal, PageHeader, Pagination],
  templateUrl: './order-list.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class OrderList {
  private readonly api = inject(PurchasingService);
  private readonly productApi = inject(ProductService);
  private readonly branchApi = inject(BranchService);
  private readonly fb = inject(FormBuilder);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nService);
  protected readonly auth = inject(AuthService);

  protected readonly statuses = STATUSES;
  protected readonly data = signal<Paged<PurchaseOrderSummary> | null>(null);
  protected readonly loading = signal(true);
  protected readonly busy = signal(false);
  protected readonly error = signal('');

  protected readonly detail = signal<PurchaseOrderDto | null>(null);

  // form (create / edit)
  protected readonly editing = signal<PurchaseOrderDto | 'new' | null>(null);
  protected readonly suppliers = signal<SupplierDto[]>([]);
  protected readonly orderable = signal<OrderableProduct[]>([]);
  protected readonly lines = signal<DraftLine[]>([{ productId: '', quantity: 1, unitCost: null }]);
  protected readonly form = this.fb.nonNullable.group({ supplierId: '', expectedDate: '', notes: '' });

  protected readonly rejecting = signal<PurchaseOrderDto | null>(null);
  protected readonly rejectForm = this.fb.nonNullable.group({ comment: '' });
  protected readonly receiving = signal<PurchaseOrderDto | null>(null);
  protected readonly received = signal<Record<string, number>>({});
  protected readonly receiveNotes = signal('');

  protected readonly policy = signal<PoPolicy | null>(null);
  protected readonly policyForm = this.fb.nonNullable.group({ tier1Limit: 1000, tier2Limit: 10000, allowSelfApproval: false });

  private status = '';
  private q = '';
  private page = 0;

  constructor() {
    if (!this.branchApi.context()) { this.branchApi.loadContext().subscribe(); }
    this.load();
  }

  protected branchName(id: string): string {
    return this.branchApi.context()?.branches.find((b) => b.id === id)?.name ?? id;
  }
  protected badge(s: PoStatus): string {
    if (s === 'RECEIVED') { return 'badge-success'; }
    if (s === 'REJECTED' || s === 'CANCELLED' || s === 'CLOSED') { return 'badge-danger'; }
    if (s === 'PENDING_APPROVAL' || s === 'PARTIALLY_RECEIVED' || s === 'APPROVED') { return 'badge-warning'; }
    return 'badge-info';
  }
  protected money(v: number | null | undefined, currency: string): string {
    return `${new Intl.NumberFormat(this.i18n.lang() === 'fr' ? 'fr-CA' : 'en-US', { minimumFractionDigits: 2, maximumFractionDigits: 2 }).format(v ?? 0)} ${currency}`;
  }
  protected ownBranch(o: { branchId: string }): boolean { return o.branchId === this.auth.branchId(); }
  protected lineTotal(): number { return this.lines().reduce((s, l) => s + (l.quantity || 0) * (l.unitCost ?? this.defaultCost(l.productId)), 0); }
  protected defaultCost(productId: string): number { return this.orderable().find((p) => p.productId === productId)?.purchasePrice ?? 0; }

  protected setStatus(v: string): void { this.status = v; this.page = 0; this.load(); }
  protected search(v: string): void { this.q = v.trim(); this.page = 0; this.load(); }
  protected goTo(p: number): void { this.page = p; this.load(); }

  // ---- detail ----
  protected open(o: PurchaseOrderSummary): void {
    this.error.set('');
    this.api.order(o.id).subscribe({ next: (d) => this.detail.set(d), error: (e: unknown) => this.toast.error(errorText(e, this.i18n)) });
  }

  // ---- create / edit ----
  protected openForm(o: PurchaseOrderDto | 'new'): void {
    this.error.set('');
    this.productApi.suppliers().subscribe((s) => this.suppliers.set(s.filter((x) => x.active)));
    this.api.orderable().subscribe((p) => this.orderable.set(p));
    if (o === 'new') {
      this.form.reset({ supplierId: '', expectedDate: '', notes: '' });
      this.lines.set([{ productId: '', quantity: 1, unitCost: null }]);
    } else {
      this.form.reset({ supplierId: o.supplierId, expectedDate: o.expectedDate ?? '', notes: o.notes ?? '' });
      this.lines.set(o.lines.map((l) => ({ productId: l.productId, quantity: l.quantityOrdered, unitCost: l.unitCost })));
    }
    this.detail.set(null);
    this.editing.set(o);
  }
  protected addLine(): void { this.lines.update((l) => [...l, { productId: '', quantity: 1, unitCost: null }]); }
  protected removeLine(i: number): void { this.lines.update((l) => l.filter((_, k) => k !== i)); }
  protected setLine(i: number, patch: Partial<DraftLine>): void { this.lines.update((l) => l.map((x, k) => (k === i ? { ...x, ...patch } : x))); }
  protected pickProduct(i: number, productId: string): void {
    this.setLine(i, { productId, unitCost: this.orderable().find((p) => p.productId === productId)?.purchasePrice ?? null });
  }

  protected save(): void {
    const v = this.form.getRawValue();
    const items = this.lines().filter((l) => l.productId && l.quantity > 0);
    if (!v.supplierId || items.length === 0) { this.error.set(this.i18n.t('po.incomplete')); return; }
    const body = {
      supplierId: v.supplierId, expectedDate: v.expectedDate || null, notes: v.notes.trim() || null,
      lines: items.map((l) => ({ productId: l.productId, quantity: l.quantity, unitCost: l.unitCost })),
    };
    const e = this.editing();
    this.busy.set(true);
    this.error.set('');
    const call = e && e !== 'new' ? this.api.update(e.id, body) : this.api.create(body);
    call.subscribe({
      next: (d) => { this.busy.set(false); this.editing.set(null); this.detail.set(d); this.toast.success(this.i18n.t('common.saved')); this.load(); },
      error: (err: unknown) => { this.busy.set(false); this.error.set(errorText(err, this.i18n)); },
    });
  }

  // ---- actions ----
  protected submit(o: PurchaseOrderDto): void { this.act(this.api.submit(o.id)); }
  protected cancel(o: PurchaseOrderDto): void { this.act(this.api.cancel(o.id)); }
  protected approve(o: PurchaseOrderDto): void { this.act(this.api.approve(o.id, null)); }
  protected close(o: PurchaseOrderDto): void { this.act(this.api.close(o.id)); }
  protected openReject(o: PurchaseOrderDto): void { this.rejectForm.reset({ comment: '' }); this.error.set(''); this.rejecting.set(o); }
  protected submitReject(): void {
    const o = this.rejecting();
    const c = this.rejectForm.getRawValue().comment.trim();
    if (!o) { return; }
    if (!c) { this.error.set(this.i18n.t('po.reasonRequired')); return; }
    this.act(this.api.reject(o.id, c), () => this.rejecting.set(null));
  }

  protected openReceive(o: PurchaseOrderDto): void {
    this.received.set(Object.fromEntries(o.lines.map((l) => [l.id, l.quantityOrdered - l.quantityReceived])));
    this.receiveNotes.set('');
    this.error.set('');
    this.receiving.set(o);
  }
  protected setReceived(id: string, v: string): void { this.received.update((r) => ({ ...r, [id]: Number(v) })); }
  protected submitReceive(): void {
    const o = this.receiving();
    if (!o) { return; }
    const r = this.received();
    const lines = o.lines.map((l) => ({ poLineId: l.id, quantity: r[l.id] ?? 0 })).filter((l) => l.quantity > 0);
    const bad = o.lines.some((l) => !Number.isInteger(r[l.id] ?? 0) || (r[l.id] ?? 0) < 0 || (r[l.id] ?? 0) > l.quantityOrdered - l.quantityReceived);
    if (lines.length === 0 || bad) { this.error.set(this.i18n.t('po.receiveInvalid')); return; }
    this.act(this.api.receive(o.id, this.receiveNotes().trim() || null, lines), () => this.receiving.set(null));
  }

  // ---- policy ----
  protected openPolicy(): void {
    this.error.set('');
    this.api.policy().subscribe((p) => {
      this.policyForm.reset({ tier1Limit: p.tier1Limit, tier2Limit: p.tier2Limit, allowSelfApproval: p.allowSelfApproval });
      this.policy.set(p);
    });
  }
  protected savePolicy(): void {
    const v = this.policyForm.getRawValue();
    if (Number(v.tier2Limit) < Number(v.tier1Limit)) { this.error.set(this.i18n.t('po.policyInvalid')); return; }
    this.busy.set(true);
    this.api.savePolicy({ tier1Limit: Number(v.tier1Limit), tier2Limit: Number(v.tier2Limit), allowSelfApproval: v.allowSelfApproval }).subscribe({
      next: () => { this.busy.set(false); this.policy.set(null); this.toast.success(this.i18n.t('common.saved')); },
      error: (e: unknown) => { this.busy.set(false); this.error.set(errorText(e, this.i18n)); },
    });
  }

  private act(call: ReturnType<PurchasingService['submit']>, done?: () => void): void {
    this.busy.set(true);
    call.subscribe({
      next: (d) => { this.busy.set(false); done?.(); this.detail.set(d); this.toast.success(this.i18n.t('common.saved')); this.load(); },
      error: (e: unknown) => { this.busy.set(false); this.error.set(errorText(e, this.i18n)); this.toast.error(errorText(e, this.i18n)); },
    });
  }

  private load(): void {
    this.loading.set(true);
    this.api.orders({ status: this.status || undefined, q: this.q || undefined, page: this.page, size: 20 }).subscribe({
      next: (d) => { this.data.set(d); this.loading.set(false); },
      error: (e: unknown) => { this.loading.set(false); this.toast.error(errorText(e, this.i18n)); },
    });
  }
}
