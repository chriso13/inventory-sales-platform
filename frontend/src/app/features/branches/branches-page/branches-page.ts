import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Can } from '../../../shared/can/can';
import { AuthService } from '../../../core/services/auth.service';
import { I18nService } from '../../../core/services/i18n.service';
import { BranchService } from '../../../core/services/branch.service';
import { ToastService } from '../../../core/services/toast.service';
import { errorText } from '../../../core/services/error.util';
import { Branch, BusinessMode, ExchangeRate } from '../../../core/models/models';
import { TranslatePipe } from '../../../core/pipes/translate.pipe';
import { PageHeader } from '../../../shared/page-header/page-header';

type Tab = 'business' | 'branches' | 'rates';

@Component({
  selector: 'app-branches-page',
  imports: [ReactiveFormsModule, TranslatePipe, PageHeader, Can],
  templateUrl: './branches-page.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class BranchesPage {
  private readonly api = inject(BranchService);
  private readonly fb = inject(FormBuilder);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nService);
  private readonly auth = inject(AuthService);

  protected readonly modes: BusinessMode[] = ['RETAIL', 'WHOLESALE', 'MIXED'];
  protected readonly tab = signal<Tab>('business');
  protected readonly busy = signal(false);
  protected readonly branches = signal<Branch[]>([]);
  protected readonly rates = signal<ExchangeRate[]>([]);
  protected readonly editingBranch = signal<Branch | null>(null);
  protected readonly branchFormOpen = signal(false);
  protected readonly canManage = computed(() => this.auth.has('BRANCH_MANAGE'));
  protected readonly canBusiness = computed(() => this.auth.has('BUSINESS_MANAGE'));

  protected readonly businessForm = this.fb.nonNullable.group({
    name: ['', [Validators.required, Validators.maxLength(150)]],
    mode: ['RETAIL' as BusinessMode, Validators.required],
    multiBranch: [false],
    defaultCurrency: ['USD', [Validators.required, Validators.pattern(/^[A-Za-z]{3}$/)]],
  });
  protected readonly branchForm = this.fb.nonNullable.group({
    code: ['', [Validators.required, Validators.maxLength(20)]],
    name: ['', [Validators.required, Validators.maxLength(120)]],
    address: [''],
    phone: [''],
    currency: ['USD', [Validators.required, Validators.pattern(/^[A-Za-z]{3}$/)]],
    active: [true],
  });
  protected readonly rateForm = this.fb.nonNullable.group({
    fromCurrency: ['', [Validators.required, Validators.pattern(/^[A-Za-z]{3}$/)]],
    toCurrency: ['', [Validators.required, Validators.pattern(/^[A-Za-z]{3}$/)]],
    rate: [1, [Validators.required, Validators.min(0.00000001)]],
    effectiveDate: [new Date().toISOString().slice(0, 10), Validators.required],
  });

  constructor() {
    this.reload();
  }

  private fail(e: unknown): void { this.busy.set(false); this.toast.error(errorText(e, this.i18n)); }
  private done(): void { this.busy.set(false); this.toast.success(this.i18n.t('common.saved')); }

  private reload(): void {
    this.api.business().subscribe({ next: (b) => this.businessForm.reset(b), error: (e: unknown) => this.fail(e) });
    this.api.branches().subscribe({ next: (b) => this.branches.set(b), error: () => undefined });
    this.api.rates().subscribe({ next: (r) => this.rates.set(r), error: () => undefined });
  }

  protected saveBusiness(): void {
    if (this.businessForm.invalid) { this.businessForm.markAllAsTouched(); return; }
    this.busy.set(true);
    this.api.saveBusiness(this.businessForm.getRawValue()).subscribe({
      next: () => { this.done(); this.api.loadContext().subscribe(); },
      error: (e: unknown) => this.fail(e),
    });
  }

  protected editBranch(b: Branch | null): void {
    this.editingBranch.set(b);
    this.branchFormOpen.set(true);
    this.branchForm.reset(b
      ? { code: b.code, name: b.name, address: b.address ?? '', phone: b.phone ?? '', currency: b.currency, active: b.active }
      : { code: '', name: '', address: '', phone: '', currency: this.businessForm.getRawValue().defaultCurrency, active: true });
  }

  protected closeBranch(): void { this.editingBranch.set(null); this.branchFormOpen.set(false); }

  protected saveBranch(): void {
    if (this.branchForm.invalid) { this.branchForm.markAllAsTouched(); return; }
    const v = this.branchForm.getRawValue();
    const body = { ...v, address: v.address || null, phone: v.phone || null };
    const cur = this.editingBranch();
    this.busy.set(true);
    (cur ? this.api.updateBranch(cur.id, body) : this.api.createBranch(body)).subscribe({
      next: () => { this.done(); this.closeBranch(); this.reload(); this.api.loadContext().subscribe(); },
      error: (e: unknown) => this.fail(e),
    });
  }

  protected saveRate(): void {
    if (this.rateForm.invalid) { this.rateForm.markAllAsTouched(); return; }
    const v = this.rateForm.getRawValue();
    this.busy.set(true);
    this.api.saveRate({ ...v, rate: Number(v.rate) }).subscribe({
      next: () => { this.done(); this.reload(); },
      error: (e: unknown) => this.fail(e),
    });
  }

  protected deleteRate(r: ExchangeRate): void {
    this.api.deleteRate(r.id).subscribe({ next: () => this.reload(), error: (e: unknown) => this.fail(e) });
  }
}
