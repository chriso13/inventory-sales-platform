import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { CreditService } from '../../../core/services/credit.service';
import { I18nService } from '../../../core/services/i18n.service';
import { ToastService } from '../../../core/services/toast.service';
import { errorText } from '../../../core/services/error.util';
import { TranslatePipe } from '../../../core/pipes/translate.pipe';
import { Icon } from '../../../shared/icon/icon';
import { PageHeader } from '../../../shared/page-header/page-header';

@Component({
  selector: 'app-credit-settings',
  imports: [ReactiveFormsModule, RouterLink, TranslatePipe, Icon, PageHeader],
  templateUrl: './credit-settings.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CreditSettingsPage {
  private readonly api = inject(CreditService);
  private readonly fb = inject(FormBuilder);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nService);

  protected readonly busy = signal(false);
  protected readonly form = this.fb.nonNullable.group({
    paymentTermDays: [30, [Validators.required, Validators.min(1), Validators.max(365)]],
    reminderDaysBefore: [3, [Validators.required, Validators.min(0), Validators.max(60)]],
    remindersEnabled: [true],
  });

  constructor() {
    this.api.settings().subscribe({
      next: (s) => this.form.reset({ paymentTermDays: s.paymentTermDays, reminderDaysBefore: s.reminderDaysBefore, remindersEnabled: s.remindersEnabled }),
      error: (e: unknown) => this.toast.error(errorText(e, this.i18n)),
    });
  }

  protected save(): void {
    if (this.form.invalid) { this.form.markAllAsTouched(); return; }
    const v = this.form.getRawValue();
    this.busy.set(true);
    this.api.saveSettings({ paymentTermDays: Number(v.paymentTermDays), reminderDaysBefore: Number(v.reminderDaysBefore), remindersEnabled: v.remindersEnabled }).subscribe({
      next: () => { this.busy.set(false); this.toast.success(this.i18n.t('common.saved')); },
      error: (e: unknown) => { this.busy.set(false); this.toast.error(errorText(e, this.i18n)); },
    });
  }

  protected runReminders(): void {
    this.busy.set(true);
    this.api.runReminders().subscribe({
      next: (r) => { this.busy.set(false); this.toast.success(this.i18n.t('credit.settings.reminded', { n: String((r as { sent?: number })?.sent ?? 0) })); },
      error: (e: unknown) => { this.busy.set(false); this.toast.error(errorText(e, this.i18n)); },
    });
  }
}
