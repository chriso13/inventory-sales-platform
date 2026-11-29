import { ChangeDetectionStrategy, Component, DestroyRef, computed, effect, inject, input, output, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { AuthService } from '../../../core/services/auth.service';
import { I18nService } from '../../../core/services/i18n.service';
import { CreditService } from '../../../core/services/credit.service';
import { SalesService } from '../../../core/services/sales.service';
import { ToastService } from '../../../core/services/toast.service';
import { errorText } from '../../../core/services/error.util';
import { AccountDto, CreditBalance, PaymentDto, PaymentMethod, SaleStatus } from '../../../core/models/models';
import { TranslatePipe } from '../../../core/pipes/translate.pipe';
import { DateTimePipe, MoneyPipe } from '../../../core/pipes/format.pipes';
import { Icon } from '../../../shared/icon/icon';
import { Modal } from '../../../shared/modal/modal';
import { StatusBadge } from '../../../shared/status-badge/status-badge';
import { StripeCard } from './stripe-card/stripe-card';

type Dialog =
  | { kind: 'bounce'; payment: PaymentDto }
  | { kind: 'refund'; payment: PaymentDto }
  | { kind: 'stripe'; payment: PaymentDto }
  | null;

@Component({
  selector: 'app-payment-panel',
  imports: [ReactiveFormsModule, TranslatePipe, MoneyPipe, DateTimePipe, Icon, Modal, StatusBadge, StripeCard],
  templateUrl: './payment-panel.html',
  styleUrl: './payment-panel.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PaymentPanel {
  readonly saleId = input.required<string>();
  readonly saleStatus = input.required<SaleStatus>();
  /** The customer of the sale (credit purchases need one). */
  readonly customerId = input<string | null>(null);
  /** Emitted after anything that can change the sale (payment accepted, check cleared, refund…). */
  readonly changed = output<void>();

  private readonly api = inject(SalesService);
  private readonly credit = inject(CreditService);
  private readonly fb = inject(FormBuilder);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nService);
  protected readonly auth = inject(AuthService);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly methods: PaymentMethod[] = ['CASH', 'CHECK', 'CREDIT_CARD', 'DEBIT_CARD'];
  protected readonly account = signal<AccountDto | null>(null);
  protected readonly loading = signal(true);
  protected readonly busy = signal(false);
  protected readonly error = signal('');
  protected readonly method = signal<PaymentMethod | 'CUSTOMER_CREDIT'>('CASH');
  protected readonly dialog = signal<Dialog>(null);
  protected readonly lastChange = signal<number | null>(null);

  protected readonly canProcess = this.auth.has('PAYMENT_PROCESS');
  protected readonly canRefund = this.auth.has('REFUND_PROCESS');
  protected readonly canCharge = this.auth.has('CREDIT_PURCHASE');
  protected readonly balance = signal<CreditBalance | null>(null);
  protected readonly noCreditAccount = signal(false);
  protected readonly canSimulate = this.auth.has('SETTINGS_MANAGE');

  protected readonly canPay = computed(() => {
    const a = this.account();
    return this.canProcess && !!a && a.remaining > 0 && ['AWAITING_PAYMENT', 'AWAITING_CLEARANCE'].includes(this.saleStatus());
  });

  /** Credit is offered only for a sale of a known customer that has no payment yet (the whole sale goes on credit). */
  protected readonly canUseCredit = computed(() => {
    const a = this.account();
    return this.canCharge && !!this.customerId() && !!a && this.saleStatus() === 'AWAITING_PAYMENT'
      && a.received === 0 && a.awaitingClearance === 0 && a.pendingCard === 0 && a.remaining > 0;
  });
  /** Cash, check, cards, plus "Customer credit" when the sale can be charged to the customer's account. */
  protected readonly methodList = computed<(PaymentMethod | 'CUSTOMER_CREDIT')[]>(() =>
    this.canUseCredit() ? [...this.methods, 'CUSTOMER_CREDIT'] : [...this.methods]);
  protected readonly creditEnough = computed(() => {
    const b = this.balance();
    const a = this.account();
    return !!b && !!a && b.canPurchase && b.available >= a.total;
  });

  protected readonly payForm = this.fb.nonNullable.group({
    amount: [0, [Validators.required, Validators.min(0.01)]],
    cashTendered: [0],
    checkNumber: [''],
    checkBank: [''],
    checkPayer: [''],
  });
  protected readonly reasonForm = this.fb.nonNullable.group({
    amount: [0, [Validators.min(0.01)]],
    reason: ['', [Validators.required, Validators.maxLength(300)]],
  });

  constructor() {
    // "Cash given" follows the amount until the cashier types a different value (e.g. a bigger bill, to get change)
    this.payForm.controls.amount.valueChanges.subscribe((v) => {
      if (this.payForm.controls.cashTendered.pristine) { this.payForm.controls.cashTendered.setValue(Number(v) || 0, { emitEvent: false }); }
    });
    effect(() => { this.saleId(); this.saleStatus(); this.load(); });
    effect(() => { this.customerId(); this.saleStatus(); this.loadBalance(); });
    // pending card payments are updated by the payment service; look again every few seconds
    const timer = setInterval(() => {
      if (this.account()?.payments.some((p) => p.status === 'PENDING')) { this.load(true); }
    }, 5000);
    this.destroyRef.onDestroy(() => { clearInterval(timer); this.destroyed = true; });
  }

  protected setMethod(m: PaymentMethod | 'CUSTOMER_CREDIT'): void { this.method.set(m); }
  protected isCard(m: PaymentMethod | 'CUSTOMER_CREDIT'): boolean { return m === 'CREDIT_CARD' || m === 'DEBIT_CARD'; }
  protected refundable(p: PaymentDto): number { return Math.max(0, p.amount - p.refundedAmount); }

  protected pay(): void {
    const v = this.payForm.getRawValue();
    const m = this.method();
    if (m === 'CUSTOMER_CREDIT') { this.chargeToCredit(); return; }
    const amount = Number(v.amount);
    if (this.payForm.controls.amount.invalid || !(amount > 0)) { this.payForm.controls.amount.markAsTouched(); return; }
    if (m === 'CASH' && Number(v.cashTendered) < amount) {
      this.error.set(this.i18n.t('payments.tenderedLow'));
      return;
    }
    this.error.set('');
    this.busy.set(true);
    this.api.pay({
      saleId: this.saleId(), method: m, amount,
      cashTendered: m === 'CASH' ? Number(v.cashTendered) : null,
      checkNumber: m === 'CHECK' ? v.checkNumber.trim() || null : null,
      checkBank: m === 'CHECK' ? v.checkBank.trim() || null : null,
      checkPayer: m === 'CHECK' ? v.checkPayer.trim() || null : null,
    }).subscribe({
      next: (p) => {
        this.busy.set(false);
        this.lastChange.set(p.cashChange && p.cashChange > 0 ? p.cashChange : null);
        if (this.isCard(p.method) && p.publishableKey && p.clientSecret && p.status === 'PENDING') {
          this.dialog.set({ kind: 'stripe', payment: p });
        } else if (this.isCard(p.method) && p.status === 'PENDING') {
          this.toast.info(this.i18n.t('payments.cardPending'));
        } else {
          this.toast.success(this.i18n.t('payments.recorded'));
        }
        this.load();
        this.changed.emit();
      },
      error: (e: unknown) => { this.busy.set(false); this.error.set(errorText(e, this.i18n)); },
    });
  }

  private loadBalance(): void {
    const c = this.customerId();
    this.balance.set(null);
    this.noCreditAccount.set(false);
    if (!c || !this.canCharge) { return; }
    this.credit.balanceOfCustomer(c).subscribe({
      next: (b) => this.balance.set(b),
      error: (e: { status?: number }) => { if (e?.status === 404) { this.noCreditAccount.set(true); } },
    });
  }

  protected chargeToCredit(): void {
    this.error.set('');
    this.busy.set(true);
    this.credit.chargeSale(this.saleId()).subscribe({
      next: () => { this.busy.set(false); this.toast.success(this.i18n.t('credit.charged')); this.load(); this.loadBalance(); this.changed.emit(); },
      error: (e: unknown) => { this.busy.set(false); this.error.set(errorText(e, this.i18n)); this.loadBalance(); },
    });
  }

  protected run(call: () => import('rxjs').Observable<unknown>, okKey = 'common.saved'): void {
    this.busy.set(true);
    call().subscribe({
      next: () => { this.busy.set(false); this.dialog.set(null); this.toast.success(this.i18n.t(okKey)); this.load(); this.changed.emit(); },
      error: (e: unknown) => { this.busy.set(false); this.toast.error(errorText(e, this.i18n)); },
    });
  }

  protected clear(p: PaymentDto): void { this.run(() => this.api.clearCheck(p.id), 'payments.cleared'); }
  protected cancel(p: PaymentDto): void { this.run(() => this.api.cancelPayment(p.id)); }
  protected sync(p: PaymentDto): void { this.run(() => this.api.syncPayment(p.id), 'payments.refreshed'); }
  protected simulate(p: PaymentDto, outcome: 'SUCCEEDED' | 'FAILED'): void { this.run(() => this.api.devCardResult(p.id, outcome)); }

  protected openBounce(p: PaymentDto): void { this.reasonForm.reset({ amount: 0, reason: '' }); this.dialog.set({ kind: 'bounce', payment: p }); }
  protected openRefund(p: PaymentDto): void {
    this.reasonForm.reset({ amount: this.refundable(p), reason: '' });
    this.dialog.set({ kind: 'refund', payment: p });
  }

  protected submitDialog(): void {
    const d = this.dialog();
    if (!d) { return; }
    if (this.reasonForm.controls.reason.invalid || (d.kind === 'refund' && this.reasonForm.controls.amount.invalid)) {
      this.reasonForm.markAllAsTouched();
      return;
    }
    const { amount, reason } = this.reasonForm.getRawValue();
    if (d.kind === 'bounce') { this.run(() => this.api.bounceCheck(d.payment.id, reason.trim()), 'payments.bounced'); }
    if (d.kind === 'refund') { this.run(() => this.api.refund(d.payment.id, Number(amount), reason.trim()), 'payments.refundDone'); }
  }

  protected stripeDone(): void {
    const d = this.dialog();
    this.dialog.set(null);
    if (d && d.kind === 'stripe') { this.sync(d.payment); }
  }

  private destroyed = false;
  private retries = 0;

  /**
   * The payment service opens the account of a new sale a moment after the sale becomes "awaiting payment".
   * Until then the account does not exist yet, so keep asking (up to ~20 s) instead of showing an empty panel.
   */
  private load(silent = false, retry = false): void {
    if (!retry) { this.retries = 0; }
    if (!silent) { this.loading.set(true); }
    this.api.account(this.saleId()).subscribe({
      next: (a) => {
        this.account.set(a);
        this.loading.set(false);
        if (this.payForm.controls.amount.pristine) { this.payForm.controls.amount.setValue(a.remaining); }
      },
      error: () => {
        if (!this.account() && this.retries < 20 && !this.destroyed) {
          this.retries++;
          setTimeout(() => { if (!this.destroyed) { this.load(true, true); } }, 1000);
        } else {
          this.loading.set(false);
        }
      },
    });
  }
}
