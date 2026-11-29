import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { AbstractControl, FormBuilder, ReactiveFormsModule, ValidationErrors, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { I18nService } from '../../../core/services/i18n.service';
import { ProductService } from '../../../core/services/product.service';
import { ToastService } from '../../../core/services/toast.service';
import { errorText } from '../../../core/services/error.util';
import { SupplierDto } from '../../../core/models/models';
import { TranslatePipe } from '../../../core/pipes/translate.pipe';
import { Can } from '../../../shared/can/can';
import { ConfirmDialog } from '../../../shared/confirm-dialog/confirm-dialog';
import { Icon } from '../../../shared/icon/icon';
import { Modal } from '../../../shared/modal/modal';
import { PageHeader } from '../../../shared/page-header/page-header';
import { StatusBadge } from '../../../shared/status-badge/status-badge';

const EMAIL_RE = /^[A-Za-z0-9._%+-]+@[A-Za-z0-9-]+(\.[A-Za-z0-9-]+)*\.[A-Za-z]{2,}$/;
const PHONE_RE = /^\+?[0-9 ().-]{4,}$/;
const strictEmail = (c: AbstractControl): ValidationErrors | null => (!c.value || EMAIL_RE.test(String(c.value).trim()) ? null : { emailFormat: true });
const phoneFormat = (c: AbstractControl): ValidationErrors | null => (!c.value || PHONE_RE.test(String(c.value).trim()) ? null : { phoneFormat: true });
const notBlank = (c: AbstractControl): ValidationErrors | null => (typeof c.value === 'string' && c.value.length > 0 && c.value.trim() === '' ? { required: true } : null);
const wholeDays = (c: AbstractControl): ValidationErrors | null => (c.value === null || c.value === '' || Number.isInteger(Number(c.value)) ? null : { terms: true });

@Component({
  selector: 'app-supplier-list',
  imports: [ReactiveFormsModule, RouterLink, TranslatePipe, Can, ConfirmDialog, Icon, Modal, PageHeader, StatusBadge],
  templateUrl: './supplier-list.html',
  styleUrl: './supplier-list.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SupplierList {
  private readonly api = inject(ProductService);
  private readonly fb = inject(FormBuilder);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nService);

  protected readonly items = signal<SupplierDto[]>([]);
  protected readonly loading = signal(true);
  protected readonly editing = signal<SupplierDto | 'new' | null>(null);
  protected readonly toDelete = signal<SupplierDto | null>(null);
  protected readonly busy = signal(false);
  protected readonly error = signal('');

  protected readonly form = this.fb.nonNullable.group({
    name: ['', [Validators.required, notBlank, Validators.maxLength(150)]],
    contactName: ['', Validators.maxLength(120)],
    email: ['', [Validators.maxLength(254), strictEmail]],
    phone: ['', [Validators.maxLength(30), phoneFormat]],
    address: ['', Validators.maxLength(300)],
    taxId: ['', Validators.maxLength(40)],
    currency: ['', Validators.pattern(/^([A-Za-z]{3})?$/)],
    paymentTermsDays: [30, [Validators.required, Validators.min(0), Validators.max(365), wholeDays]],
    notes: ['', Validators.maxLength(1000)],
    active: [true],
  });

  protected invalid(name: keyof typeof this.form.controls): boolean {
    const c = this.form.controls[name];
    return c.touched && c.invalid;
  }

  /** Translated message for the first failing rule of a control, or '' when it is fine. */
  protected fieldError(name: keyof typeof this.form.controls): string {
    const c = this.form.controls[name];
    if (!c.touched || !c.errors) { return ''; }
    const e = c.errors;
    const max: Record<string, string> = { name: 'nameMax', contactName: 'contactMax', email: 'emailMax', phone: 'phoneMax', address: 'addressMax', taxId: 'taxMax', notes: 'notesMax' };
    const key = e['required'] ? 'required'
      : e['maxlength'] ? max[name]
      : e['emailFormat'] ? 'emailFormat'
      : e['phoneFormat'] ? 'phoneFormat'
      : e['pattern'] ? 'currency'
      : e['min'] || e['max'] || e['terms'] ? 'terms'
      : '';
    return key ? this.i18n.t('suppliers.err.' + key) : '';
  }

  constructor() { this.load(); }

  protected open(s: SupplierDto | 'new'): void {
    this.error.set('');
    this.editing.set(s);
    if (s === 'new') { this.form.reset({ name: '', contactName: '', email: '', phone: '', address: '', taxId: '', currency: '', paymentTermsDays: 30, notes: '', active: true }); }
    else {
      this.form.reset({
        name: s.name, contactName: s.contactName ?? '', email: s.email ?? '', phone: s.phone ?? '', address: s.address ?? '', active: s.active,
        taxId: s.taxId ?? '', currency: s.currency ?? '', paymentTermsDays: s.paymentTermsDays ?? 30, notes: s.notes ?? '',
      });
    }
  }

  protected save(): void {
    if (this.form.invalid) { this.form.markAllAsTouched(); this.error.set(this.i18n.t('suppliers.err.fixBelow')); return; }
    const v = this.form.getRawValue();
    const body = {
      name: v.name.trim(), contactName: v.contactName.trim() || null, email: v.email.trim() || null,
      phone: v.phone.trim() || null, address: v.address.trim() || null, active: v.active,
      taxId: v.taxId.trim() || null, currency: v.currency.trim().toUpperCase(), paymentTermsDays: Number(v.paymentTermsDays),
      notes: v.notes.trim() || null,
    };
    const e = this.editing();
    this.busy.set(true);
    const call = e && e !== 'new' ? this.api.updateSupplier(e.id, body) : this.api.createSupplier(body);
    call.subscribe({
      next: () => { this.busy.set(false); this.editing.set(null); this.toast.success(this.i18n.t('common.saved')); this.load(); },
      error: (err: unknown) => { this.busy.set(false); this.error.set(errorText(err, this.i18n)); },
    });
  }

  protected remove(): void {
    const s = this.toDelete();
    if (!s) { return; }
    this.busy.set(true);
    this.api.deleteSupplier(s.id).subscribe({
      next: () => { this.busy.set(false); this.toDelete.set(null); this.toast.success(this.i18n.t('common.deleted')); this.load(); },
      error: (err: unknown) => { this.busy.set(false); this.toDelete.set(null); this.toast.error(errorText(err, this.i18n)); },
    });
  }

  private load(): void {
    this.loading.set(true);
    this.api.suppliers().subscribe({
      next: (s) => { this.items.set(s); this.loading.set(false); },
      error: (e: unknown) => { this.loading.set(false); this.toast.error(errorText(e, this.i18n)); },
    });
  }
}
