import { ChangeDetectionStrategy, Component, effect, inject, input, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { CustomerService } from '../../../core/services/customer.service';
import { I18nService } from '../../../core/services/i18n.service';
import { ToastService } from '../../../core/services/toast.service';
import { errorText } from '../../../core/services/error.util';
import { CustomerRequest, CustomerType, PriceLevel } from '../../../core/models/models';
import { TranslatePipe } from '../../../core/pipes/translate.pipe';
import { PageHeader } from '../../../shared/page-header/page-header';

@Component({
  selector: 'app-customer-form',
  imports: [ReactiveFormsModule, RouterLink, TranslatePipe, PageHeader],
  templateUrl: './customer-form.html',
  styleUrl: './customer-form.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CustomerForm {
  readonly id = input<string>();

  private readonly fb = inject(FormBuilder);
  private readonly api = inject(CustomerService);
  private readonly router = inject(Router);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nService);

  protected readonly busy = signal(false);
  protected readonly loading = signal(false);
  protected readonly error = signal('');
  protected readonly type = signal<CustomerType>('INDIVIDUAL');

  protected readonly form = this.fb.nonNullable.group({
    type: ['INDIVIDUAL' as CustomerType, Validators.required],
    firstName: [''], lastName: [''], companyName: [''],
    email: ['', Validators.email], phone: [''],
    addressLine: [''], city: [''], state: [''], postalCode: [''], country: [''],
    notes: ['', Validators.maxLength(500)],
    priceLevel: ['RETAIL' as PriceLevel],
  });

  constructor() {
    effect(() => {
      const id = this.id();
      if (!id) { return; }
      this.loading.set(true);
      this.api.get(id).subscribe({
        next: (c) => {
          this.form.patchValue({
            type: c.type, firstName: c.firstName ?? '', lastName: c.lastName ?? '', companyName: c.companyName ?? '',
            email: c.email ?? '', phone: c.phone ?? '', addressLine: c.addressLine ?? '', city: c.city ?? '', state: c.state ?? '',
            postalCode: c.postalCode ?? '', country: c.country ?? '', notes: c.notes ?? '', priceLevel: c.priceLevel ?? 'RETAIL',
          });
          this.type.set(c.type);
          this.loading.set(false);
        },
        error: (e: unknown) => { this.loading.set(false); this.error.set(errorText(e, this.i18n)); },
      });
    });
  }

  protected setType(t: CustomerType): void { this.type.set(t); this.form.controls.type.setValue(t); }

  protected save(): void {
    const v = this.form.getRawValue();
    const business = v.type === 'BUSINESS';
    const missing = business ? !v.companyName.trim() : !v.firstName.trim() || !v.lastName.trim();
    if (this.form.invalid || missing) {
      this.form.markAllAsTouched();
      this.error.set(this.i18n.t(business ? 'customers.companyRequired' : 'customers.nameRequired'));
      return;
    }
    const n = (s: string) => s.trim() || null;
    const body: CustomerRequest = {
      type: v.type, firstName: business ? null : n(v.firstName), lastName: business ? null : n(v.lastName),
      companyName: business ? n(v.companyName) : null, email: n(v.email), phone: n(v.phone), addressLine: n(v.addressLine),
      city: n(v.city), state: n(v.state), postalCode: n(v.postalCode), country: n(v.country), notes: n(v.notes), priceLevel: v.priceLevel,
    };
    this.busy.set(true);
    this.error.set('');
    const id = this.id();
    (id ? this.api.update(id, body) : this.api.create(body)).subscribe({
      next: () => { this.busy.set(false); this.toast.success(this.i18n.t('common.saved')); void this.router.navigateByUrl('/customers'); },
      error: (e: unknown) => { this.busy.set(false); this.error.set(errorText(e, this.i18n)); },
    });
  }
}
