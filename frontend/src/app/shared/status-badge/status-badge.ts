import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { TranslatePipe } from '../../core/pipes/translate.pipe';

const GOOD = ['ACTIVE', 'IN_STOCK', 'COMPLETED', 'PAID', 'SUCCEEDED', 'READY', 'SENT', 'REFUNDED', 'CLEARED', 'RECEIVED'];
const WARN = ['LOW_STOCK', 'PENDING', 'AWAITING_PAYMENT', 'AWAITING_CLEARANCE', 'GENERATING', 'SENDING', 'REFUND_PENDING', 'PENDING_STOCK', 'PARTIALLY_REFUNDED', 'SUSPENDED', 'OPEN', 'APPROVED'];
const BAD = ['OUT_OF_STOCK', 'FAILED', 'CANCELLED', 'BOUNCED', 'STOCK_FAILED', 'EXPIRED', 'COMMIT_FAILED', 'REFUND_FAILED', 'INACTIVE', 'CLOSED', 'REVERSED', 'WRITTEN_OFF', 'REJECTED'];

/** Colored label for a status code. Text comes from the "status.<CODE>" translation. */
@Component({
  selector: 'app-status-badge',
  imports: [TranslatePipe],
  templateUrl: './status-badge.html',
  styleUrl: './status-badge.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class StatusBadge {
  readonly status = input.required<string>();
  protected readonly kind = computed(() => {
    const s = this.status();
    return GOOD.includes(s) ? 'success' : WARN.includes(s) ? 'warning' : BAD.includes(s) ? 'danger' : 'info';
  });
  protected readonly key = computed(() => `status.${this.status()}`);
}
