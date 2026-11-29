import { ChangeDetectionStrategy, Component, OnInit, inject, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { I18nService } from '../../../core/services/i18n.service';
import { SalesService } from '../../../core/services/sales.service';
import { errorText } from '../../../core/services/error.util';
import { Receipt } from '../../../core/models/models';
import { TranslatePipe } from '../../../core/pipes/translate.pipe';
import { DateTimePipe, MoneyPipe } from '../../../core/pipes/format.pipes';
import { Icon } from '../../../shared/icon/icon';

@Component({
  selector: 'app-receipt',
  imports: [RouterLink, TranslatePipe, MoneyPipe, DateTimePipe, Icon],
  templateUrl: './receipt.html',
  styleUrl: './receipt.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ReceiptView implements OnInit {
  readonly id = input.required<string>();

  private readonly api = inject(SalesService);
  private readonly i18n = inject(I18nService);

  protected readonly receipt = signal<Receipt | null>(null);
  protected readonly error = signal('');

  protected load(): void {
    this.api.receipt(this.id()).subscribe({
      next: (r) => this.receipt.set(r),
      error: (e: unknown) => this.error.set(errorText(e, this.i18n)),
    });
  }

  ngOnInit(): void { this.load(); }

  protected print(): void { window.print(); }
}
