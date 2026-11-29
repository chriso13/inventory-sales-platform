import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { CreditService } from '../../../core/services/credit.service';
import { I18nService } from '../../../core/services/i18n.service';
import { ToastService } from '../../../core/services/toast.service';
import { errorText } from '../../../core/services/error.util';
import { ReceivableAging } from '../../../core/models/models';
import { TranslatePipe } from '../../../core/pipes/translate.pipe';
import { MoneyPipe } from '../../../core/pipes/format.pipes';
import { PageHeader } from '../../../shared/page-header/page-header';

/** What customers owe by how late it is. A branch sees its own credit sales; head office sees every branch. */
@Component({
  selector: 'app-receivables',
  imports: [RouterLink, TranslatePipe, MoneyPipe, PageHeader],
  templateUrl: './receivables.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class Receivables {
  private readonly api = inject(CreditService);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nService);

  protected readonly data = signal<ReceivableAging | null>(null);
  protected readonly loading = signal(true);

  constructor() { this.load(); }

  protected load(asOf?: string): void {
    this.loading.set(true);
    this.api.receivablesAging(asOf || undefined).subscribe({
      next: (d) => { this.data.set(d); this.loading.set(false); },
      error: (e: unknown) => { this.loading.set(false); this.toast.error(errorText(e, this.i18n)); },
    });
  }
}
