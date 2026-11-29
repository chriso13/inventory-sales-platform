import { ChangeDetectionStrategy, Component, DestroyRef, effect, inject, input, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { interval } from 'rxjs';
import { AuthService } from '../../../core/services/auth.service';
import { I18nService } from '../../../core/services/i18n.service';
import { SalesService } from '../../../core/services/sales.service';
import { ToastService } from '../../../core/services/toast.service';
import { errorText } from '../../../core/services/error.util';
import { SaleDto } from '../../../core/models/models';
import { TranslatePipe } from '../../../core/pipes/translate.pipe';
import { DateTimePipe, MoneyPipe } from '../../../core/pipes/format.pipes';
import { Icon } from '../../../shared/icon/icon';
import { Modal } from '../../../shared/modal/modal';
import { PageHeader } from '../../../shared/page-header/page-header';
import { StatusBadge } from '../../../shared/status-badge/status-badge';
import { PaymentPanel } from '../payment-panel/payment-panel';
import { ReturnPanel } from '../return-panel/return-panel';

/** Statuses that are still moving on their own; the page refreshes until they settle. */
const MOVING = ['PENDING_STOCK'];

@Component({
  selector: 'app-sale-detail',
  imports: [ReactiveFormsModule, RouterLink, TranslatePipe, MoneyPipe, DateTimePipe, Icon, Modal, PageHeader, StatusBadge, PaymentPanel, ReturnPanel],
  templateUrl: './sale-detail.html',
  styleUrl: './sale-detail.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SaleDetail {
  readonly id = input.required<string>();

  private readonly api = inject(SalesService);
  private readonly fb = inject(FormBuilder);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nService);
  private readonly destroyRef = inject(DestroyRef);
  protected readonly auth = inject(AuthService);

  protected readonly sale = signal<SaleDto | null>(null);
  protected readonly loading = signal(true);
  protected readonly error = signal('');
  protected readonly cancelOpen = signal(false);
  protected readonly busy = signal(false);
  protected readonly cancelForm = this.fb.nonNullable.group({ reason: ['', [Validators.required, Validators.maxLength(300)]] });

  constructor() {
    effect(() => { this.id(); this.reload(); });
    interval(2500).pipe(takeUntilDestroyed(this.destroyRef)).subscribe(() => {
      const s = this.sale();
      if (s && MOVING.includes(s.status)) { this.reload(true); }
    });
  }

  protected reload(silent = false): void {
    if (!silent) { this.loading.set(true); }
    this.api.get(this.id()).subscribe({
      next: (s) => { this.sale.set(s); this.loading.set(false); },
      error: (e: unknown) => { this.loading.set(false); this.error.set(errorText(e, this.i18n)); },
    });
  }

  protected canCancel(s: SaleDto): boolean {
    return this.auth.has('SALE_CANCEL') && ['AWAITING_PAYMENT', 'AWAITING_CLEARANCE'].includes(s.status);
  }

  protected showPayments(s: SaleDto): boolean {
    return this.auth.has('PAYMENT_VIEW') && !['PENDING_STOCK', 'STOCK_FAILED'].includes(s.status);
  }

  protected cancel(): void {
    if (this.cancelForm.invalid) { this.cancelForm.markAllAsTouched(); return; }
    this.busy.set(true);
    this.api.cancel(this.id(), this.cancelForm.getRawValue().reason.trim()).subscribe({
      next: (s) => { this.busy.set(false); this.cancelOpen.set(false); this.sale.set(s); this.toast.success(this.i18n.t('sales.cancelled')); },
      error: (e: unknown) => { this.busy.set(false); this.toast.error(errorText(e, this.i18n)); },
    });
  }
}
