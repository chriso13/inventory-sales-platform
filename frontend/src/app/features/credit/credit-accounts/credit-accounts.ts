import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { CreditService } from '../../../core/services/credit.service';
import { I18nService } from '../../../core/services/i18n.service';
import { ToastService } from '../../../core/services/toast.service';
import { debounce } from '../../../core/services/debounce';
import { errorText } from '../../../core/services/error.util';
import { CreditAccount, CreditCustomerOption, Paged } from '../../../core/models/models';
import { TranslatePipe } from '../../../core/pipes/translate.pipe';
import { MoneyPipe } from '../../../core/pipes/format.pipes';
import { Can } from '../../../shared/can/can';
import { Icon } from '../../../shared/icon/icon';
import { Modal } from '../../../shared/modal/modal';
import { PageHeader } from '../../../shared/page-header/page-header';
import { Pagination } from '../../../shared/pagination/pagination';
import { StatusBadge } from '../../../shared/status-badge/status-badge';

@Component({
  selector: 'app-credit-accounts',
  imports: [ReactiveFormsModule, RouterLink, TranslatePipe, MoneyPipe, Can, Icon, Modal, PageHeader, Pagination, StatusBadge],
  templateUrl: './credit-accounts.html',
  styleUrl: './credit-accounts.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CreditAccounts {
  private readonly api = inject(CreditService);
  private readonly fb = inject(FormBuilder);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nService);

  protected readonly data = signal<Paged<CreditAccount> | null>(null);
  protected readonly loading = signal(true);
  protected readonly creating = signal(false);
  protected readonly busy = signal(false);
  protected readonly error = signal('');
  protected readonly options = signal<CreditCustomerOption[]>([]);
  protected readonly chosen = signal<CreditCustomerOption | null>(null);

  protected readonly initialQuery = this.route.snapshot.queryParamMap.get('q') ?? '';
  private q = this.initialQuery;
  private status = '';
  private page = 0;

  protected readonly form = this.fb.nonNullable.group({
    creditLimit: [500, [Validators.required, Validators.min(0)]],
    expiresOn: [''],
    notes: ['', [Validators.maxLength(500)]],
  });

  protected readonly onSearch = debounce((v: string) => { this.q = v.trim(); this.page = 0; this.load(); }, 300);
  protected readonly onFind = debounce((v: string) => this.findCustomers(v.trim()), 300);

  constructor() { this.load(); }

  protected setStatus(v: string): void { this.status = v; this.page = 0; this.load(); }
  protected goTo(p: number): void { this.page = p; this.load(); }

  protected openCreate(): void {
    this.chosen.set(null);
    this.error.set('');
    this.form.reset({ creditLimit: 500, expiresOn: '', notes: '' });
    this.creating.set(true);
    this.findCustomers('');
  }

  private findCustomers(q: string): void {
    this.api.customersWithoutAccount(q).subscribe({
      next: (o) => this.options.set(o),
      error: (e: unknown) => this.error.set(errorText(e, this.i18n)),
    });
  }

  protected create(): void {
    const c = this.chosen();
    if (!c) { this.error.set(this.i18n.t('credit.pickCustomer')); return; }
    if (this.form.invalid) { this.form.markAllAsTouched(); return; }
    const v = this.form.getRawValue();
    this.busy.set(true);
    this.error.set('');
    this.api.create({ customerId: c.customerId, creditLimit: Number(v.creditLimit), expiresOn: v.expiresOn || null, notes: v.notes.trim() || null }).subscribe({
      next: (a) => { this.busy.set(false); this.creating.set(false); this.toast.success(this.i18n.t('credit.created')); void this.router.navigate(['/credit/accounts', a.id]); },
      error: (e: unknown) => { this.busy.set(false); this.error.set(errorText(e, this.i18n)); },
    });
  }

  private load(): void {
    this.loading.set(true);
    this.api.accounts({ q: this.q, status: this.status, page: this.page, size: 20 }).subscribe({
      next: (d) => { this.data.set(d); this.loading.set(false); },
      error: (e: unknown) => { this.loading.set(false); this.toast.error(errorText(e, this.i18n)); },
    });
  }
}
