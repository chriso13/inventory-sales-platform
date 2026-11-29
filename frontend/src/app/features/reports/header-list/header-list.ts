import { ChangeDetectionStrategy, Component, DestroyRef, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { I18nService } from '../../../core/services/i18n.service';
import { ReportService } from '../../../core/services/report.service';
import { ToastService } from '../../../core/services/toast.service';
import { errorText } from '../../../core/services/error.util';
import { ReportHeaderDto, ReportHeaderRequest } from '../../../core/models/models';
import { TranslatePipe } from '../../../core/pipes/translate.pipe';
import { ConfirmDialog } from '../../../shared/confirm-dialog/confirm-dialog';
import { Icon } from '../../../shared/icon/icon';
import { Modal } from '../../../shared/modal/modal';
import { PageHeader } from '../../../shared/page-header/page-header';

/** Black or white, whichever is easier to read on the given background colour (#RRGGBB). */
export function textOn(hex: string): string {
  const m = /^#([0-9a-f]{6})$/i.exec(hex);
  if (!m) { return '#ffffff'; }
  const n = parseInt(m[1], 16);
  const lum = (0.299 * ((n >> 16) & 255) + 0.587 * ((n >> 8) & 255) + 0.114 * (n & 255)) / 255;
  return lum > 0.62 ? '#111827' : '#ffffff';
}

/** The form works with plain strings (empty = not set); the API wants null for "not set". */
interface HeaderForm {
  name: string; companyName: string; tagline: string; address: string; contact: string; footerText: string;
  accentColor: string; isDefault: boolean;
}

const EMPTY: HeaderForm = {
  name: '', companyName: '', tagline: '', address: '', contact: '', footerText: '', accentColor: '#1f3a5f', isDefault: false,
};

/** Create, change and delete the headers that can be chosen before a report is generated. */
@Component({
  selector: 'app-header-list',
  imports: [ReactiveFormsModule, RouterLink, TranslatePipe, ConfirmDialog, Icon, Modal, PageHeader],
  templateUrl: './header-list.html',
  styleUrl: './header-list.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class HeaderList {
  private readonly api = inject(ReportService);
  private readonly fb = inject(FormBuilder);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nService);

  protected readonly items = signal<ReportHeaderDto[]>([]);
  protected readonly loading = signal(true);
  protected readonly editing = signal<ReportHeaderDto | 'new' | null>(null);
  protected readonly toDelete = signal<ReportHeaderDto | null>(null);
  protected readonly busy = signal(false);
  protected readonly error = signal('');
  /** What the form holds right now, for the live preview. */
  protected readonly draft = signal<HeaderForm>(EMPTY);
  protected readonly textOn = textOn;

  protected readonly form = this.fb.nonNullable.group({
    name: ['', [Validators.required, Validators.maxLength(120)]],
    companyName: ['', [Validators.required, Validators.maxLength(150)]],
    tagline: ['', Validators.maxLength(200)],
    address: ['', Validators.maxLength(300)],
    contact: ['', Validators.maxLength(200)],
    footerText: ['', Validators.maxLength(300)],
    accentColor: ['#1f3a5f', [Validators.required, Validators.pattern(/^#[0-9a-fA-F]{6}$/)]],
    isDefault: [false],
  });

  constructor() {
    this.form.valueChanges.pipe(takeUntilDestroyed(inject(DestroyRef))).subscribe(() => this.draft.set(this.form.getRawValue()));
    this.load();
  }

  protected open(h: ReportHeaderDto | 'new'): void {
    this.error.set('');
    this.editing.set(h);
    const v: HeaderForm = h === 'new'
      ? { ...EMPTY, isDefault: this.items().length === 0 }   // the first header is the default
      : { name: h.name, companyName: h.companyName, tagline: h.tagline ?? '', address: h.address ?? '', contact: h.contact ?? '',
          footerText: h.footerText ?? '', accentColor: h.accentColor.toLowerCase(), isDefault: h.isDefault };
    this.form.reset(v);
    this.draft.set(v);
  }

  protected save(): void {
    if (this.form.invalid) { this.form.markAllAsTouched(); return; }
    const v = this.form.getRawValue();
    const orNull = (x: string): string | null => (x.trim() ? x.trim() : null);
    const body: ReportHeaderRequest = {
      name: v.name.trim(), companyName: v.companyName.trim(), tagline: orNull(v.tagline), address: orNull(v.address),
      contact: orNull(v.contact), footerText: orNull(v.footerText), accentColor: v.accentColor, isDefault: v.isDefault,
    };
    const e = this.editing();
    this.busy.set(true);
    (e && e !== 'new' ? this.api.updateHeader(e.id, body) : this.api.addHeader(body)).subscribe({
      next: () => { this.busy.set(false); this.editing.set(null); this.toast.success(this.i18n.t('common.saved')); this.load(); },
      error: (err: unknown) => { this.busy.set(false); this.error.set(errorText(err, this.i18n)); },
    });
  }

  protected remove(): void {
    const h = this.toDelete();
    if (!h) { return; }
    this.busy.set(true);
    this.api.deleteHeader(h.id).subscribe({
      next: () => { this.busy.set(false); this.toDelete.set(null); this.toast.success(this.i18n.t('common.deleted')); this.load(); },
      error: (err: unknown) => { this.busy.set(false); this.toDelete.set(null); this.toast.error(errorText(err, this.i18n)); },
    });
  }

  private load(): void {
    this.loading.set(true);
    this.api.headers().subscribe({
      next: (h) => { this.items.set(h); this.loading.set(false); },
      error: (e: unknown) => { this.loading.set(false); this.toast.error(errorText(e, this.i18n)); },
    });
  }
}
