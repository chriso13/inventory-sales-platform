import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { AuditService } from '../../../core/services/audit.service';
import { AuditVerificationRun } from '../../../core/models/models';
import { DateTimePipe } from '../../../core/pipes/format.pipes';
import { TranslatePipe } from '../../../core/pipes/translate.pipe';

/** The history of integrity checks, the nightly ones and the ones people ran by hand. */
@Component({
  selector: 'app-audit-runs',
  imports: [TranslatePipe, DateTimePipe],
  templateUrl: './audit-runs.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AuditRuns {
  private readonly api = inject(AuditService);
  protected readonly runs = signal<AuditVerificationRun[]>([]);

  constructor() { this.reload(); }

  /** Also called by the parent after a manual check, so the new line shows up. */
  reload(): void { this.api.verificationRuns().subscribe({ next: (r) => this.runs.set(r), error: () => undefined }); }
}
