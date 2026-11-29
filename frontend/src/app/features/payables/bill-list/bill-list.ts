import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule } from '@angular/forms';
import { AuthService } from '../../../core/services/auth.service';
import { BranchService } from '../../../core/services/branch.service';
import { I18nService } from '../../../core/services/i18n.service';
import { PayablesService } from '../../../core/services/payables.service';
import { ProductService } from '../../../core/services/product.service';
import { ToastService } from '../../../core/services/toast.service';
import { errorText } from '../../../core/services/error.util';
import { AgingDto, BillDto, BillPayment, BillStatus, BillSummary, BillableOrder, Paged, SupplierDto } from '../../../core/models/models';
import { TranslatePipe } from '../../../core/pipes/translate.pipe';
import { Can } from '../../../shared/can/can';
import { Icon } from '../../../shared/icon/icon';
import { Modal } from '../../../shared/modal/modal';
import { PageHeader } from '../../../shared/page-header/page-header';
import { Pagination } from '../../../shared/pagination/pagination';

const STATUSES: BillStatus[] = ['OPEN', 'PARTIALLY_PAID', 'PAID', 'VOID'];
const METHODS = ['CASH', 'CHECK', 'BANK_TRANSFER', 'CARD'];

/** Supplier bills of the working branch: record, pay (all or part), void, and the aging of what is owed. */
@Component({
  selector: 'app-bill-list',
  imports: [ReactiveFormsModule, TranslatePipe, Can, Icon, Modal, PageHeader, Pagination],
  templateUrl: './bill-list.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class BillList {
  private readonly api = inject(PayablesService);
  private readonly productApi = inject(ProductService);
  private readonly branchApi = inject(BranchService);
  private readonly fb = inject(FormBuilder);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nService);
  protected readonly auth = inject(AuthService);

  protected readonly statuses = STATUSES;
  protected readonly methods = METHODS;
  protected readonly tab = signal<'bills' | 'aging'>('bills');
  protected readonly data = signal<Paged<BillSummary> | null>(null);
  protected readonly aging = signal<AgingDto | null>(null);
  protected readonly loading = signal(true);
  protected readonly busy = signal(false);
  protected readonly error = signal('');
  protected readonly detail = signal<BillDto | null>(null);

  // new bill
  protected readonly creating = signal(false);
  protected readonly billable = signal<BillableOrder[]>([]);
  protected readonly suppliers = signal<SupplierDto[]>([]);
  protected readonly billForm = this.fb.nonNullable.group({
    purchaseOrderId: '', supplierId: '', supplierInvoiceNo: '', currency: '', invoiceDate: '', dueDate: '', subtotal: 0, tax: 0, notes: '',
  });

  // pay / void
  protected readonly paying = signal<BillDto | null>(null);
  protected readonly payForm = this.fb.nonNullable.group({ amount: 0, method: 'BANK_TRANSFER', paidOn: '', reference: '' });
  protected readonly voiding = signal<{ kind: 'bill' | 'payment'; id: string } | null>(null);
  protected readonly voidForm = this.fb.nonNullable.group({ reason: '' });

  private status = '';
  private q = '';
  private overdue = false;
  private page = 0;

  constructor() {
    if (!this.branchApi.context()) { this.branchApi.loadContext().subscribe(); }
    this.load();
  }

  protected branchName(id: string): string {
    return this.branchApi.context()?.branches.find((b) => b.id === id)?.name ?? id;
  }
  protected badge(b: BillSummary): string {
    if (b.status === 'PAID') { return 'badge-success'; }
    if (b.status === 'VOID') { return 'badge-danger'; }
    return b.overdue ? 'badge-danger' : b.status === 'PARTIALLY_PAID' ? 'badge-warning' : 'badge-info';
  }
  protected money(v: number | null | undefined, currency: string): string {
    return `${new Intl.NumberFormat(this.i18n.lang() === 'fr' ? 'fr-CA' : 'en-US', { minimumFractionDigits: 2, maximumFractionDigits: 2 }).format(v ?? 0)} ${currency}`;
  }
  protected canPayBill(b: BillSummary): boolean { return (b.status === 'OPEN' || b.status === 'PARTIALLY_PAID') && b.branchId === this.auth.branchId(); }
  protected canVoidBill(d: BillDto): boolean { return d.summary.status !== 'VOID' && d.summary.amountPaid === 0 && d.summary.branchId === this.auth.branchId(); }
  protected activePayments(d: BillDto): BillPayment[] { return d.payments; }

  // ---- list ----
  protected setTab(t: 'bills' | 'aging'): void { this.tab.set(t); this.load(); }
  protected setStatus(v: string): void { this.status = v; this.page = 0; this.load(); }
  protected setOverdue(v: boolean): void { this.overdue = v; this.page = 0; this.load(); }
  protected search(v: string): void { this.q = v.trim(); this.page = 0; this.load(); }
  protected goTo(p: number): void { this.page = p; this.load(); }

  protected load(): void {
    this.loading.set(true);
    if (this.tab() === 'aging') {
      this.api.aging().subscribe({
        next: (a) => { this.aging.set(a); this.loading.set(false); },
        error: (e: unknown) => { this.loading.set(false); this.toast.error(errorText(e, this.i18n)); },
      });
      return;
    }
    this.api.bills({ status: this.status, overdue: this.overdue, q: this.q, page: this.page, size: 20 }).subscribe({
      next: (d) => { this.data.set(d); this.loading.set(false); },
      error: (e: unknown) => { this.loading.set(false); this.toast.error(errorText(e, this.i18n)); },
    });
  }

  protected open(b: BillSummary): void {
    this.error.set('');
    this.api.bill(b.id).subscribe({ next: (d) => this.detail.set(d), error: (e: unknown) => this.toast.error(errorText(e, this.i18n)) });
  }

  // ---- new bill ----
  protected openCreate(): void {
    this.error.set('');
    this.api.billable().subscribe((o) => this.billable.set(o));
    this.productApi.suppliers().subscribe((s) => this.suppliers.set(s.filter((x) => x.active)));
    this.billForm.reset({ purchaseOrderId: '', supplierId: '', supplierInvoiceNo: '', currency: '', invoiceDate: new Date().toISOString().slice(0, 10), dueDate: '', subtotal: 0, tax: 0, notes: '' });
    this.creating.set(true);
  }
  protected pickOrder(id: string): void {
    const o = this.billable().find((x) => x.id === id);
    this.billForm.patchValue({ purchaseOrderId: id });
    if (o) { this.billForm.patchValue({ supplierId: o.supplierId, currency: o.currency, subtotal: Math.max(0, +(o.receivedValue - o.billedSubtotal).toFixed(2)) }); }
  }
  protected selectedOrder(): BillableOrder | undefined { return this.billable().find((x) => x.id === this.billForm.controls.purchaseOrderId.value); }
  protected saveBill(): void {
    const v = this.billForm.getRawValue();
    if ((!v.purchaseOrderId && !v.supplierId) || !v.supplierInvoiceNo.trim() || !v.invoiceDate || !(v.subtotal + v.tax > 0)) {
      this.error.set(this.i18n.t('ap.incomplete'));
      return;
    }
    this.busy.set(true);
    this.error.set('');
    this.api.create({
      purchaseOrderId: v.purchaseOrderId || null, supplierId: v.purchaseOrderId ? null : v.supplierId,
      supplierInvoiceNo: v.supplierInvoiceNo.trim(), currency: v.purchaseOrderId ? null : (v.currency || null),
      invoiceDate: v.invoiceDate, dueDate: v.dueDate || null, subtotal: v.subtotal, tax: v.tax || null, notes: v.notes.trim() || null,
    }).subscribe({
      next: (d) => { this.busy.set(false); this.creating.set(false); this.detail.set(d); this.toast.success(this.i18n.t('common.saved')); this.load(); },
      error: (e: unknown) => { this.busy.set(false); this.error.set(errorText(e, this.i18n)); },
    });
  }

  // ---- pay ----
  protected openPay(d: BillDto): void {
    this.error.set('');
    this.payForm.reset({ amount: d.summary.outstanding, method: 'BANK_TRANSFER', paidOn: '', reference: '' });
    this.detail.set(null);
    this.paying.set(d);
  }
  protected submitPay(): void {
    const d = this.paying();
    const v = this.payForm.getRawValue();
    if (!d || !(v.amount > 0)) { this.error.set(this.i18n.t('ap.amountRequired')); return; }
    this.busy.set(true);
    this.error.set('');
    this.api.pay(d.summary.id, { amount: v.amount, method: v.method, paidOn: v.paidOn || null, reference: v.reference.trim() || null }).subscribe({
      next: (r) => { this.busy.set(false); this.paying.set(null); this.detail.set(r); this.toast.success(this.i18n.t('ap.paid')); this.load(); },
      error: (e: unknown) => { this.busy.set(false); this.error.set(errorText(e, this.i18n)); },
    });
  }

  // ---- void ----
  protected openVoid(kind: 'bill' | 'payment', id: string): void {
    this.error.set('');
    this.voidForm.reset({ reason: '' });
    this.voiding.set({ kind, id });
  }
  protected submitVoid(): void {
    const t = this.voiding();
    const reason = this.voidForm.getRawValue().reason.trim();
    if (!t || !reason) { this.error.set(this.i18n.t('po.reasonRequired')); return; }
    this.busy.set(true);
    this.error.set('');
    const call = t.kind === 'bill' ? this.api.voidBill(t.id, reason) : this.api.voidPayment(t.id, reason);
    call.subscribe({
      next: (r) => { this.busy.set(false); this.voiding.set(null); this.detail.set(r); this.toast.success(this.i18n.t('common.saved')); this.load(); },
      error: (e: unknown) => { this.busy.set(false); this.error.set(errorText(e, this.i18n)); },
    });
  }
}
