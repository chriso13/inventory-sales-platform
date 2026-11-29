import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { Observable } from 'rxjs';
import { AuthService } from '../../../core/services/auth.service';
import { CreditService } from '../../../core/services/credit.service';
import { I18nService } from '../../../core/services/i18n.service';
import { ToastService } from '../../../core/services/toast.service';
import { errorText } from '../../../core/services/error.util';
import {
  CreditAccount, CreditPayment, CreditPaymentMethod, CreditPurchase, CreditStatement, CreditStatus, CreditTransaction, Paged,
} from '../../../core/models/models';
import { TranslatePipe } from '../../../core/pipes/translate.pipe';
import { DateTimePipe, MoneyPipe } from '../../../core/pipes/format.pipes';
import { Icon } from '../../../shared/icon/icon';
import { Modal } from '../../../shared/modal/modal';
import { PageHeader } from '../../../shared/page-header/page-header';
import { Pagination } from '../../../shared/pagination/pagination';
import { StatusBadge } from '../../../shared/status-badge/status-badge';

type Dialog =
  | { kind: 'limit' }
  | { kind: 'status'; status: CreditStatus }
  | { kind: 'bounce'; payment: CreditPayment }
  | { kind: 'writeoff'; purchase: CreditPurchase }
  | null;

@Component({
  selector: 'app-credit-account',
  imports: [ReactiveFormsModule, RouterLink, TranslatePipe, MoneyPipe, DateTimePipe, Icon, Modal, PageHeader, Pagination, StatusBadge],
  templateUrl: './credit-account.html',
  styleUrl: './credit-account.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CreditAccountPage {
  private readonly api = inject(CreditService);
  private readonly fb = inject(FormBuilder);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nService);
  private readonly route = inject(ActivatedRoute);
  protected readonly auth = inject(AuthService);

  protected readonly id = this.route.snapshot.paramMap.get('id') ?? '';
  protected readonly account = signal<CreditAccount | null>(null);
  protected readonly purchases = signal<CreditPurchase[]>([]);
  protected readonly payments = signal<Paged<CreditPayment> | null>(null);
  protected readonly ledger = signal<Paged<CreditTransaction> | null>(null);
  protected readonly statement = signal<CreditStatement | null>(null);
  protected readonly loading = signal(true);
  protected readonly busy = signal(false);
  protected readonly error = signal('');
  protected readonly dialog = signal<Dialog>(null);
  protected readonly tab = signal<'purchases' | 'payments' | 'ledger' | 'statement'>('purchases');
  protected readonly tabs = ['purchases', 'payments', 'ledger', 'statement'] as const;
  protected readonly mode = signal<'full' | 'partial'>('full');
  protected readonly method = signal<CreditPaymentMethod>('CASH');
  protected readonly methods: CreditPaymentMethod[] = ['CASH', 'CHECK', 'CREDIT_CARD', 'DEBIT_CARD'];
  protected isCard(m: CreditPaymentMethod): boolean { return m === 'CREDIT_CARD' || m === 'DEBIT_CARD'; }
  protected readonly lastRemaining = signal<number | null>(null);

  protected readonly canView = this.auth.has('CREDIT_VIEW');
  protected readonly canManage = this.auth.has('CREDIT_MANAGE');
  protected readonly canPay = this.auth.has('CREDIT_PAYMENT');
  protected readonly canWriteOff = this.auth.has('CREDIT_WRITEOFF') && this.auth.headOffice();

  protected readonly canRepay = computed(() => {
    const a = this.account();
    return this.canPay && !!a && a.status !== 'CLOSED' && a.outstanding > 0;
  });

  private ledgerPage = 0;
  private paymentPage = 0;
  private key = crypto.randomUUID();

  protected readonly payForm = this.fb.nonNullable.group({
    amount: [0, [Validators.min(0.01)]],
    checkNumber: [''],
    checkBank: [''],
  });
  protected readonly limitForm = this.fb.nonNullable.group({
    creditLimit: [0, [Validators.required, Validators.min(0)]],
    expiresOn: [''],
    reason: ['', [Validators.required, Validators.maxLength(300)]],
  });
  protected readonly reasonForm = this.fb.nonNullable.group({ reason: ['', [Validators.maxLength(300)]] });
  protected readonly range = this.fb.nonNullable.group({ from: [''], to: [''] });

  constructor() { this.load(); }

  // ------------------------------------------------------------------ loading
  protected load(): void {
    this.api.account(this.id).subscribe({
      next: (a) => { this.account.set(a); this.loading.set(false); },
      error: (e: unknown) => { this.loading.set(false); this.error.set(errorText(e, this.i18n)); },
    });
    this.api.purchases(this.id).subscribe({ next: (p) => this.purchases.set(p), error: () => undefined });
    this.loadPayments();
    this.loadLedger();
  }

  private loadPayments(): void {
    this.api.payments(this.id, this.paymentPage).subscribe({ next: (p) => this.payments.set(p), error: () => undefined });
  }
  private loadLedger(): void {
    this.api.transactions(this.id, { page: this.ledgerPage, size: 25 }).subscribe({ next: (l) => this.ledger.set(l), error: () => undefined });
  }
  protected ledgerTo(p: number): void { this.ledgerPage = p; this.loadLedger(); }
  protected paymentsTo(p: number): void { this.paymentPage = p; this.loadPayments(); }

  protected setTab(t: 'purchases' | 'payments' | 'ledger' | 'statement'): void {
    this.tab.set(t);
    if (t === 'statement' && !this.statement()) { this.loadStatement(); }
  }

  protected loadStatement(): void {
    const { from, to } = this.range.getRawValue();
    this.api.statement(this.id, from || undefined, to || undefined).subscribe({
      next: (s) => { this.statement.set(s); this.range.setValue({ from: s.from, to: s.to }); },
      error: (e: unknown) => this.toast.error(errorText(e, this.i18n)),
    });
  }

  protected downloadCsv(): void {
    const { from, to } = this.range.getRawValue();
    this.api.statementCsv(this.id, from || undefined, to || undefined).subscribe({
      next: (blob) => {
        const url = URL.createObjectURL(blob);
        const a = document.createElement('a');
        a.href = url;
        a.download = `credit-statement-${this.account()?.accountNumber ?? this.id}.csv`;
        a.click();
        URL.revokeObjectURL(url);
      },
      error: (e: unknown) => this.toast.error(errorText(e, this.i18n)),
    });
  }

  protected print(): void { window.print(); }

  // ------------------------------------------------------------------ repayment
  protected setMode(m: 'full' | 'partial'): void { this.mode.set(m); }
  protected setMethod(m: CreditPaymentMethod): void { this.method.set(m); }

  protected repay(): void {
    const a = this.account();
    if (!a) { return; }
    const v = this.payForm.getRawValue();
    const full = this.mode() === 'full';
    const amount = Number(v.amount);
    if (!full && (!(amount > 0) || amount > a.outstanding)) {
      this.error.set(this.i18n.t('credit.pay.amountRange', { max: String(a.outstanding) }));
      return;
    }
    this.error.set('');
    this.busy.set(true);
    const m = this.method();
    this.api.pay({
      accountId: a.id, amount: full ? null : amount, full, method: m,
      checkNumber: m === 'CHECK' ? v.checkNumber.trim() || null : null,
      checkBank: m === 'CHECK' ? v.checkBank.trim() || null : null,
    }, this.key).subscribe({
      next: (p) => {
        this.busy.set(false);
        this.key = crypto.randomUUID();
        this.lastRemaining.set(p.status === 'SUCCEEDED' ? p.remainingAfter : null);
        this.toast.success(this.i18n.t(p.status === 'SUCCEEDED' ? 'credit.pay.done' : 'credit.pay.pending'));
        this.payForm.reset({ amount: 0, checkNumber: '', checkBank: '' });
        this.reloadAll();
      },
      error: (e: unknown) => { this.busy.set(false); this.error.set(errorText(e, this.i18n)); },
    });
  }

  private reloadAll(): void { this.statement.set(null); this.load(); if (this.tab() === 'statement') { this.loadStatement(); } }

  private run(call: () => Observable<unknown>, okKey = 'common.saved'): void {
    this.busy.set(true);
    call().subscribe({
      next: () => { this.busy.set(false); this.dialog.set(null); this.toast.success(this.i18n.t(okKey)); this.reloadAll(); },
      error: (e: unknown) => { this.busy.set(false); this.toast.error(errorText(e, this.i18n)); },
    });
  }

  protected clear(p: CreditPayment): void { this.run(() => this.api.clearCheck(p.id), 'credit.pay.cleared'); }
  protected approveCard(p: CreditPayment, ok: boolean): void { this.run(() => this.api.cardResult(p.id, ok ? 'SUCCEEDED' : 'FAILED')); }

  // ------------------------------------------------------------------ dialogs
  protected openLimit(): void {
    const a = this.account();
    if (!a) { return; }
    this.limitForm.reset({ creditLimit: a.creditLimit, expiresOn: a.expiresOn ?? '', reason: '' });
    this.dialog.set({ kind: 'limit' });
  }
  protected openStatus(status: CreditStatus): void { this.reasonForm.reset({ reason: '' }); this.dialog.set({ kind: 'status', status }); }
  protected openWriteOff(p: CreditPurchase): void { this.reasonForm.reset({ reason: '' }); this.dialog.set({ kind: 'writeoff', purchase: p }); }
  protected openBounce(p: CreditPayment): void { this.reasonForm.reset({ reason: '' }); this.dialog.set({ kind: 'bounce', payment: p }); }

  protected submitDialog(): void {
    const d = this.dialog();
    if (!d) { return; }
    if (d.kind === 'limit') {
      if (this.limitForm.invalid) { this.limitForm.markAllAsTouched(); return; }
      const v = this.limitForm.getRawValue();
      this.run(() => this.api.setLimit(this.id, Number(v.creditLimit), v.expiresOn || null, v.reason.trim()));
    } else if (d.kind === 'status') {
      this.run(() => this.api.setStatus(this.id, d.status, this.reasonForm.getRawValue().reason.trim() || null));
    } else if (d.kind === 'writeoff') {
      const reason = this.reasonForm.getRawValue().reason.trim();
      if (!reason) { this.reasonForm.controls.reason.setErrors({ required: true }); this.reasonForm.markAllAsTouched(); return; }
      this.run(() => this.api.writeOff(d.purchase.id, reason), 'ar.writtenOff');
    } else {
      const reason = this.reasonForm.getRawValue().reason.trim();
      if (!reason) { this.reasonForm.controls.reason.setErrors({ required: true }); this.reasonForm.markAllAsTouched(); return; }
      this.run(() => this.api.bounceCheck(d.payment.id, reason), 'credit.pay.bounced');
    }
  }
}
