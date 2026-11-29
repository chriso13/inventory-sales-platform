import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { AuditService } from '../../../core/services/audit.service';
import { I18nService } from '../../../core/services/i18n.service';
import { ToastService } from '../../../core/services/toast.service';
import { errorText } from '../../../core/services/error.util';
import { saveBlob } from '../../../core/services/download.util';
import { AuditArchive, AuditSettings } from '../../../core/models/models';
import { DateTimePipe } from '../../../core/pipes/format.pipes';
import { TranslatePipe } from '../../../core/pipes/translate.pipe';

/** Archive and nightly-check switches, and the sealed monthly archives. Nothing here deletes an audit line. */
@Component({
  selector: 'app-audit-settings',
  imports: [TranslatePipe, DateTimePipe],
  templateUrl: './audit-settings.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AuditSettingsView {
  private readonly api = inject(AuditService);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nService);

  protected readonly settings = signal<AuditSettings | null>(null);
  protected readonly archives = signal<AuditArchive[]>([]);
  protected readonly busy = signal(false);
  protected readonly months = signal(12);
  protected readonly nightly = signal(true);

  private month = '';

  /** The finished months that can be archived: the 36 before this one, newest first. */
  protected readonly monthChoices: string[] = (() => {
    const now = new Date();
    const out: string[] = [];
    for (let i = 1; i <= 36; i++) {
      const d = new Date(now.getFullYear(), now.getMonth() - i, 1);
      out.push(`${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}`);
    }
    return out;
  })();

  constructor() {
    this.api.settings().subscribe({
      next: (s) => { this.settings.set(s); this.months.set(s.archiveAfterMonths); this.nightly.set(s.nightlyVerify); },
      error: (e: unknown) => this.toast.error(errorText(e, this.i18n)),
    });
    this.loadArchives();
  }

  private loadArchives(): void {
    this.api.archives().subscribe({ next: (a) => this.archives.set(a), error: () => undefined });
  }

  protected setMonths(v: string): void { this.months.set(Math.max(0, Math.min(120, Number(v) || 0))); }
  protected setMonth(v: string): void { this.month = v; }

  protected save(): void {
    this.busy.set(true);
    this.api.saveSettings(this.months(), this.nightly()).subscribe({
      next: (s) => { this.busy.set(false); this.settings.set(s); this.toast.success(this.i18n.t('audit.settings.saved')); },
      error: (e: unknown) => { this.busy.set(false); this.toast.error(errorText(e, this.i18n)); },
    });
  }

  protected archiveNow(): void {
    this.busy.set(true);
    this.api.runArchive(this.month || undefined).subscribe({
      next: (a) => { this.busy.set(false); this.archives.set(a.length > 1 ? a : this.archives()); this.loadArchives(); this.toast.success(this.i18n.t('audit.settings.archived')); },
      error: (e: unknown) => { this.busy.set(false); this.toast.error(errorText(e, this.i18n)); },
    });
  }

  protected download(a: AuditArchive): void {
    this.api.downloadArchive(a.id).subscribe({
      next: (blob) => saveBlob(blob, `audit-archive-${a.month}.jsonl.gz`),
      error: (e: unknown) => this.toast.error(errorText(e, this.i18n)),
    });
  }

  protected short(h: string): string { return h.slice(0, 12) + '…'; }
  protected size(bytes: number): string {
    return bytes < 1048576 ? `${(bytes / 1024).toFixed(1)} KB` : `${(bytes / 1048576).toFixed(1)} MB`;
  }
}
