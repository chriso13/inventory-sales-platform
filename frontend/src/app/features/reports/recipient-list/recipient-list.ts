import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { I18nService } from '../../../core/services/i18n.service';
import { ReportService } from '../../../core/services/report.service';
import { ToastService } from '../../../core/services/toast.service';
import { errorText } from '../../../core/services/error.util';
import { RecipientDto } from '../../../core/models/models';
import { TranslatePipe } from '../../../core/pipes/translate.pipe';
import { ConfirmDialog } from '../../../shared/confirm-dialog/confirm-dialog';
import { Icon } from '../../../shared/icon/icon';
import { Modal } from '../../../shared/modal/modal';
import { PageHeader } from '../../../shared/page-header/page-header';
import { StatusBadge } from '../../../shared/status-badge/status-badge';

@Component({
  selector: 'app-recipient-list',
  imports: [ReactiveFormsModule, RouterLink, TranslatePipe, ConfirmDialog, Icon, Modal, PageHeader, StatusBadge],
  templateUrl: './recipient-list.html',
  styleUrl: './recipient-list.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RecipientList {
  private readonly api = inject(ReportService);
  private readonly fb = inject(FormBuilder);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nService);

  protected readonly items = signal<RecipientDto[]>([]);
  protected readonly loading = signal(true);
  protected readonly editing = signal<RecipientDto | 'new' | null>(null);
  protected readonly toDelete = signal<RecipientDto | null>(null);
  protected readonly busy = signal(false);
  protected readonly error = signal('');

  protected readonly form = this.fb.nonNullable.group({
    email: ['', [Validators.required, Validators.email]],
    name: ['', [Validators.required, Validators.maxLength(120)]],
    language: ['en'],
    weekly: [true], monthly: [true], annual: [true], active: [true],
  });

  constructor() { this.load(); }

  protected open(r: RecipientDto | 'new'): void {
    this.error.set('');
    this.editing.set(r);
    if (r === 'new') { this.form.reset({ email: '', name: '', language: this.i18n.lang(), weekly: true, monthly: true, annual: true, active: true }); }
    else { this.form.reset({ email: r.email, name: r.name, language: r.language, weekly: r.weekly, monthly: r.monthly, annual: r.annual, active: r.active }); }
  }

  protected save(): void {
    if (this.form.invalid) { this.form.markAllAsTouched(); return; }
    const v = this.form.getRawValue();
    const body = { ...v, email: v.email.trim(), name: v.name.trim() };
    const e = this.editing();
    this.busy.set(true);
    (e && e !== 'new' ? this.api.updateRecipient(e.id, body) : this.api.addRecipient(body)).subscribe({
      next: () => { this.busy.set(false); this.editing.set(null); this.toast.success(this.i18n.t('common.saved')); this.load(); },
      error: (err: unknown) => { this.busy.set(false); this.error.set(errorText(err, this.i18n)); },
    });
  }

  protected remove(): void {
    const r = this.toDelete();
    if (!r) { return; }
    this.busy.set(true);
    this.api.deleteRecipient(r.id).subscribe({
      next: () => { this.busy.set(false); this.toDelete.set(null); this.toast.success(this.i18n.t('common.deleted')); this.load(); },
      error: (err: unknown) => { this.busy.set(false); this.toDelete.set(null); this.toast.error(errorText(err, this.i18n)); },
    });
  }

  private load(): void {
    this.loading.set(true);
    this.api.recipients().subscribe({
      next: (r) => { this.items.set(r); this.loading.set(false); },
      error: (e: unknown) => { this.loading.set(false); this.toast.error(errorText(e, this.i18n)); },
    });
  }
}
