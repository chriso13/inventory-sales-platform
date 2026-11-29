import { ChangeDetectionStrategy, Component, effect, inject, input, output, signal } from '@angular/core';
import { AuthService } from '../../../core/services/auth.service';
import { I18nService } from '../../../core/services/i18n.service';
import { SalesService } from '../../../core/services/sales.service';
import { ToastService } from '../../../core/services/toast.service';
import { errorText } from '../../../core/services/error.util';
import { ReturnDto, SaleDto } from '../../../core/models/models';
import { TranslatePipe } from '../../../core/pipes/translate.pipe';
import { DateTimePipe, MoneyPipe } from '../../../core/pipes/format.pipes';
import { Modal } from '../../../shared/modal/modal';
import { StatusBadge } from '../../../shared/status-badge/status-badge';

@Component({
  selector: 'app-return-panel',
  imports: [TranslatePipe, MoneyPipe, DateTimePipe, Modal, StatusBadge],
  templateUrl: './return-panel.html',
  styleUrl: './return-panel.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ReturnPanel {
  readonly sale = input.required<SaleDto>();
  readonly changed = output<void>();

  private readonly api = inject(SalesService);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nService);
  protected readonly auth = inject(AuthService);

  protected readonly returns = signal<ReturnDto[]>([]);
  protected readonly open = signal(false);
  protected readonly qty = signal<Record<string, number>>({});
  protected readonly reason = signal('');
  protected readonly busy = signal(false);
  protected readonly error = signal('');

  constructor() {
    effect(() => { this.sale(); this.load(); });
  }

  protected nameOf(productId: string): string {
    return this.sale().lines.find((l) => l.productId === productId)?.productName ?? productId;
  }

  /** A sale can hold the same product as a case line and a unit line, so returns are keyed per line. */
  protected key(l: { productId: string; unit?: string }): string { return `${l.productId}:${l.unit ?? 'UNIT'}`; }

  protected left(l: { quantity: number; returnedQuantity: number }): number { return l.quantity - l.returnedQuantity; }

  protected canReturn(): boolean {
    const s = this.sale();
    return this.auth.has('REFUND_PROCESS') && s.status === 'COMPLETED' && s.lines.some((l) => this.left(l) > 0);
  }

  protected start(): void {
    this.qty.set({});
    this.reason.set('');
    this.error.set('');
    this.open.set(true);
  }

  protected setQty(key: string, max: number, v: string): void {
    const n = Math.min(Math.max(0, Math.floor(Number(v) || 0)), max);
    this.qty.update((q) => ({ ...q, [key]: n }));
  }

  protected submit(): void {
    const items = Object.entries(this.qty()).filter(([, n]) => n > 0).map(([key, quantity]) => {
      const [productId, unit] = key.split(':');
      return { productId, quantity, unit: unit === 'CASE' ? 'CASE' as const : 'UNIT' as const };
    });
    if (items.length === 0) { this.error.set(this.i18n.t('returns.pickItems')); return; }
    if (!this.reason().trim()) { this.error.set(this.i18n.t('returns.reasonRequired')); return; }
    this.busy.set(true);
    this.error.set('');
    this.api.createReturn(this.sale().id, items, this.reason().trim()).subscribe({
      next: () => { this.busy.set(false); this.open.set(false); this.toast.success(this.i18n.t('returns.created')); this.load(); this.changed.emit(); },
      error: (e: unknown) => { this.busy.set(false); this.error.set(errorText(e, this.i18n)); },
    });
  }

  private load(): void {
    this.api.returns(this.sale().id).subscribe({ next: (r) => this.returns.set(r), error: () => this.returns.set([]) });
  }
}
