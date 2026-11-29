import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { AuthService } from '../../../core/services/auth.service';
import { BranchService } from '../../../core/services/branch.service';
import { I18nService } from '../../../core/services/i18n.service';
import { InventoryService } from '../../../core/services/inventory.service';
import { ToastService } from '../../../core/services/toast.service';
import { errorText } from '../../../core/services/error.util';
import { Paged, StockItemDto, TransferDto } from '../../../core/models/models';
import { TranslatePipe } from '../../../core/pipes/translate.pipe';
import { DateTimePipe } from '../../../core/pipes/format.pipes';
import { Can } from '../../../shared/can/can';
import { Icon } from '../../../shared/icon/icon';
import { Modal } from '../../../shared/modal/modal';
import { PageHeader } from '../../../shared/page-header/page-header';
import { Pagination } from '../../../shared/pagination/pagination';
import { StatusBadge } from '../../../shared/status-badge/status-badge';

interface DraftLine { productId: string; quantity: number; }

/** Stock transfers between branches: request, approve (sender), confirm receipt (receiver). */
@Component({
  selector: 'app-transfer-list',
  imports: [ReactiveFormsModule, RouterLink, TranslatePipe, DateTimePipe, Can, Icon, Modal, PageHeader, Pagination, StatusBadge],
  templateUrl: './transfer-list.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TransferList {
  private readonly api = inject(InventoryService);
  private readonly branchApi = inject(BranchService);
  private readonly fb = inject(FormBuilder);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nService);
  protected readonly auth = inject(AuthService);

  protected readonly data = signal<Paged<TransferDto> | null>(null);
  protected readonly loading = signal(true);
  protected readonly busy = signal(false);
  protected readonly error = signal('');
  protected readonly stock = signal<StockItemDto[]>([]);

  protected readonly creating = signal(false);
  protected readonly lines = signal<DraftLine[]>([{ productId: '', quantity: 1 }]);
  protected readonly createForm = this.fb.nonNullable.group({ toBranchId: '', notes: '' });

  protected readonly rejecting = signal<TransferDto | null>(null);
  protected readonly rejectForm = this.fb.nonNullable.group({ reason: '' });

  protected readonly receiving = signal<TransferDto | null>(null);
  protected readonly received = signal<Record<string, number>>({});

  private page = 0;

  constructor() {
    if (!this.branchApi.context()) { this.branchApi.loadContext().subscribe(); }
    this.load();
  }

  protected branchName(id: string): string {
    return this.branchApi.context()?.branches.find((b) => b.id === id)?.name ?? id;
  }

  protected destinations() {
    const mine = this.auth.branchId();
    return (this.branchApi.context()?.branches ?? []).filter((b) => b.active && b.id !== mine);
  }

  protected goTo(p: number): void { this.page = p; this.load(); }

  // ---- request ----
  protected openCreate(): void {
    this.createForm.reset({ toBranchId: '', notes: '' });
    this.lines.set([{ productId: '', quantity: 1 }]);
    this.error.set('');
    this.api.items({ page: 0, size: 200 }).subscribe((d) => this.stock.set(d.items.filter((i) => i.availableQuantity > 0)));
    this.creating.set(true);
  }
  protected addLine(): void { this.lines.update((l) => [...l, { productId: '', quantity: 1 }]); }
  protected removeLine(i: number): void { this.lines.update((l) => l.filter((_, k) => k !== i)); }
  protected setLine(i: number, patch: Partial<DraftLine>): void {
    this.lines.update((l) => l.map((x, k) => (k === i ? { ...x, ...patch } : x)));
  }

  protected submitCreate(): void {
    const v = this.createForm.getRawValue();
    const items = this.lines().filter((l) => l.productId && l.quantity > 0);
    if (!v.toBranchId || items.length === 0) { this.error.set(this.i18n.t('transfers.incomplete')); return; }
    this.busy.set(true);
    this.error.set('');
    this.api.requestTransfer({ toBranchId: v.toBranchId, notes: v.notes.trim() || null, items }).subscribe({
      next: () => { this.busy.set(false); this.creating.set(false); this.toast.success(this.i18n.t('transfers.requested')); this.load(); },
      error: (e: unknown) => { this.busy.set(false); this.error.set(errorText(e, this.i18n)); },
    });
  }

  // ---- sender side ----
  protected approve(t: TransferDto): void { this.act(this.api.approveTransfer(t.id)); }
  protected cancel(t: TransferDto): void { this.act(this.api.cancelTransfer(t.id)); }
  protected openReject(t: TransferDto): void { this.rejectForm.reset({ reason: '' }); this.error.set(''); this.rejecting.set(t); }
  protected submitReject(): void {
    const t = this.rejecting();
    const reason = this.rejectForm.getRawValue().reason.trim();
    if (!t) { return; }
    if (!reason) { this.error.set(this.i18n.t('transfers.reasonRequired')); return; }
    this.act(this.api.rejectTransfer(t.id, reason), () => this.rejecting.set(null));
  }

  // ---- receiver side ----
  protected openReceive(t: TransferDto): void {
    this.received.set(Object.fromEntries(t.lines.map((l) => [l.productId, l.quantity])));
    this.error.set('');
    this.receiving.set(t);
  }
  protected setReceived(productId: string, value: string): void {
    this.received.update((r) => ({ ...r, [productId]: Number(value) }));
  }
  protected submitReceive(): void {
    const t = this.receiving();
    if (!t) { return; }
    const r = this.received();
    const items = t.lines.map((l) => ({ productId: l.productId, receivedQuantity: r[l.productId] ?? l.quantity }));
    if (items.some((i, k) => !Number.isInteger(i.receivedQuantity) || i.receivedQuantity < 0 || i.receivedQuantity > t.lines[k].quantity)) {
      this.error.set(this.i18n.t('transfers.receivedInvalid'));
      return;
    }
    this.act(this.api.receiveTransfer(t.id, items), () => this.receiving.set(null));
  }

  private act(call: ReturnType<InventoryService['approveTransfer']>, done?: () => void): void {
    this.busy.set(true);
    call.subscribe({
      next: () => { this.busy.set(false); done?.(); this.toast.success(this.i18n.t('common.saved')); this.load(); },
      error: (e: unknown) => { this.busy.set(false); this.error.set(errorText(e, this.i18n)); this.toast.error(errorText(e, this.i18n)); },
    });
  }

  private load(): void {
    this.loading.set(true);
    this.api.transfers({ page: this.page, size: 20 }).subscribe({
      next: (d) => { this.data.set(d); this.loading.set(false); },
      error: (e: unknown) => { this.loading.set(false); this.toast.error(errorText(e, this.i18n)); },
    });
  }
}
