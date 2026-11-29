import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { DomSanitizer, SafeHtml } from '@angular/platform-browser';
import { I18nService } from '../../../core/services/i18n.service';
import { NotificationService } from '../../../core/services/notification.service';
import { ToastService } from '../../../core/services/toast.service';
import { errorText } from '../../../core/services/error.util';
import { NotificationDto, Paged } from '../../../core/models/models';
import { TranslatePipe } from '../../../core/pipes/translate.pipe';
import { DateTimePipe, NumberPipe } from '../../../core/pipes/format.pipes';
import { Icon } from '../../../shared/icon/icon';
import { Modal } from '../../../shared/modal/modal';
import { PageHeader } from '../../../shared/page-header/page-header';
import { Pagination } from '../../../shared/pagination/pagination';
import { StatusBadge } from '../../../shared/status-badge/status-badge';

@Component({
  selector: 'app-notification-list',
  imports: [ReactiveFormsModule, TranslatePipe, DateTimePipe, NumberPipe, Icon, Modal, PageHeader, Pagination, StatusBadge],
  templateUrl: './notification-list.html',
  styleUrl: './notification-list.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class NotificationList {
  private readonly api = inject(NotificationService);
  private readonly fb = inject(FormBuilder);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nService);
  private readonly sanitizer = inject(DomSanitizer);

  protected readonly statuses = ['PENDING', 'SENDING', 'SENT', 'FAILED'];
  protected readonly types = ['REPORT', 'LOW_STOCK', 'RECEIPT', 'REFUND', 'TEST'];
  protected readonly data = signal<Paged<NotificationDto> | null>(null);
  protected readonly counts = signal<Record<string, number>>({});
  protected readonly loading = signal(true);
  protected readonly status = signal('');
  protected readonly detail = signal<NotificationDto | null>(null);
  protected readonly testOpen = signal(false);
  protected readonly busy = signal(false);
  protected readonly error = signal('');

  protected readonly body = computed<SafeHtml | null>(() => {
    const d = this.detail();
    // The HTML is produced by our own notification service and is shown inside a sandboxed iframe (no scripts).
    return d?.bodyHtml ? this.sanitizer.bypassSecurityTrustHtml(d.bodyHtml) : null;
  });

  protected readonly testForm = this.fb.nonNullable.group({
    email: ['', [Validators.required, Validators.email]],
    language: [this.i18n.lang()],
  });

  private type = '';
  private page = 0;

  constructor() { this.load(); }

  protected setStatus(s: string): void { this.status.set(this.status() === s ? '' : s); this.page = 0; this.load(); }
  protected setType(v: string): void { this.type = v; this.page = 0; this.load(); }
  protected goTo(p: number): void { this.page = p; this.load(); }

  protected view(n: NotificationDto): void {
    this.detail.set(n);
    this.api.get(n.id).subscribe((full) => this.detail.set(full));
  }

  protected retry(n: NotificationDto): void {
    this.api.retry(n.id).subscribe({
      next: () => { this.toast.success(this.i18n.t('notifications.retried')); this.detail.set(null); this.load(); },
      error: (e: unknown) => this.toast.error(errorText(e, this.i18n)),
    });
  }

  protected sendTest(): void {
    if (this.testForm.invalid) { this.testForm.markAllAsTouched(); return; }
    const v = this.testForm.getRawValue();
    this.busy.set(true);
    this.error.set('');
    this.api.sendTest(v.email.trim(), v.language).subscribe({
      next: () => { this.busy.set(false); this.testOpen.set(false); this.toast.success(this.i18n.t('notifications.testQueued')); this.load(); },
      error: (e: unknown) => { this.busy.set(false); this.error.set(errorText(e, this.i18n)); },
    });
  }

  protected load(): void {
    this.loading.set(true);
    this.api.summary().subscribe({ next: (c) => this.counts.set(c), error: () => undefined });
    this.api.list({ status: this.status(), type: this.type, page: this.page, size: 20 }).subscribe({
      next: (d) => { this.data.set(d); this.loading.set(false); },
      error: (e: unknown) => { this.loading.set(false); this.toast.error(errorText(e, this.i18n)); },
    });
  }
}
