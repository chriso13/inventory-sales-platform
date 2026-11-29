import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule } from '@angular/forms';
import { AuthService } from '../../../core/services/auth.service';
import { BranchService } from '../../../core/services/branch.service';
import { I18nService } from '../../../core/services/i18n.service';
import { RegisterService } from '../../../core/services/register.service';
import { ToastService } from '../../../core/services/toast.service';
import { errorText } from '../../../core/services/error.util';
import { CashRegister, Paged, RegisterSettings, ShiftDto, ShiftSummary } from '../../../core/models/models';
import { TranslatePipe } from '../../../core/pipes/translate.pipe';
import { DateTimePipe } from '../../../core/pipes/format.pipes';
import { Can } from '../../../shared/can/can';
import { Icon } from '../../../shared/icon/icon';
import { Modal } from '../../../shared/modal/modal';
import { PageHeader } from '../../../shared/page-header/page-header';
import { Pagination } from '../../../shared/pagination/pagination';

type Dialog = 'in' | 'out' | 'close' | 'review' | 'manage' | null;

/** The cashier's shift (open, paid-in/out, close with a blind count) and, for managers, the shift history. */
@Component({
  selector: 'app-register-page',
  imports: [ReactiveFormsModule, TranslatePipe, DateTimePipe, Can, Icon, Modal, PageHeader, Pagination],
  templateUrl: './register-page.html',
  styleUrl: './register-page.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RegisterPage {
  private readonly api = inject(RegisterService);
  private readonly branchApi = inject(BranchService);
  private readonly fb = inject(FormBuilder);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nService);
  protected readonly auth = inject(AuthService);

  protected readonly canOperate = this.auth.has('REGISTER_OPERATE');
  protected readonly canView = this.auth.has('REGISTER_VIEW');

  protected readonly mine = signal<ShiftDto | null>(null);
  protected readonly minLoaded = signal(false);
  protected readonly registers = signal<CashRegister[]>([]);
  protected readonly settings = signal<RegisterSettings | null>(null);
  protected readonly history = signal<Paged<ShiftSummary> | null>(null);
  protected readonly detail = signal<ShiftDto | null>(null);
  protected readonly dialog = signal<Dialog>(null);
  protected readonly busy = signal(false);
  protected readonly error = signal('');

  protected readonly openForm = this.fb.nonNullable.group({ registerId: '', openingFloat: 0 });
  protected readonly moveForm = this.fb.nonNullable.group({ amount: 0, reason: '' });
  protected readonly closeForm = this.fb.nonNullable.group({ countedCash: 0, notes: '' });
  protected readonly reviewForm = this.fb.nonNullable.group({ note: '' });
  protected readonly registerForm = this.fb.nonNullable.group({ name: '' });
  protected readonly settingsForm = this.fb.nonNullable.group({ requireShiftForCash: false, varianceTolerance: 5 });

  private status = '';
  private needsReview = false;
  private page = 0;

  constructor() {
    if (!this.branchApi.context()) { this.branchApi.loadContext().subscribe(); }
    this.api.registers().subscribe((r) => this.registers.set(r));
    this.api.settings().subscribe((s) => { this.settings.set(s); this.settingsForm.reset(s); });
    this.loadMine();
    this.loadHistory();
  }

  protected branchName(id: string): string { return this.branchApi.context()?.branches.find((b) => b.id === id)?.name ?? id; }
  protected money(v: number | null | undefined, branchId?: string): string {
    const cur = this.branchApi.context()?.branches.find((b) => b.id === (branchId ?? this.auth.branchId()))?.currency ?? '';
    return `${new Intl.NumberFormat(this.i18n.lang() === 'fr' ? 'fr-CA' : 'en-US', { minimumFractionDigits: 2, maximumFractionDigits: 2 }).format(v ?? 0)} ${cur}`.trim();
  }
  protected myRegisters(): CashRegister[] { return this.registers().filter((r) => r.active && r.branchId === this.auth.branchId()); }
  protected branchRegisters(): CashRegister[] { return this.registers().filter((r) => r.branchId === this.auth.branchId()); }

  private loadMine(): void {
    if (!this.canOperate) { this.minLoaded.set(true); return; }
    this.api.current().subscribe({
      next: (s) => { this.mine.set(s); this.minLoaded.set(true); },
      error: () => this.minLoaded.set(true),
    });
  }
  protected loadHistory(): void {
    if (!this.canView) { return; }
    this.api.shifts({ status: this.status, needsReview: this.needsReview, page: this.page, size: 15 }).subscribe({
      next: (h) => this.history.set(h),
      error: (e: unknown) => this.toast.error(errorText(e, this.i18n)),
    });
  }
  protected setStatus(v: string): void { this.status = v; this.page = 0; this.loadHistory(); }
  protected setNeedsReview(v: boolean): void { this.needsReview = v; this.page = 0; this.loadHistory(); }
  protected goTo(p: number): void { this.page = p; this.loadHistory(); }

  protected openDetail(s: ShiftSummary): void {
    this.error.set('');
    this.api.shift(s.id).subscribe({ next: (d) => this.detail.set(d), error: (e: unknown) => this.toast.error(errorText(e, this.i18n)) });
  }

  // ---- actions ----
  private run(call: () => ReturnType<RegisterService['open']>, ok: string, after: (s: ShiftDto) => void): void {
    this.busy.set(true);
    this.error.set('');
    call().subscribe({
      next: (s) => { this.busy.set(false); this.dialog.set(null); this.toast.success(this.i18n.t(ok)); after(s); this.loadHistory(); },
      error: (e: unknown) => { this.busy.set(false); this.error.set(errorText(e, this.i18n)); },
    });
  }

  protected openShift(): void {
    const v = this.openForm.getRawValue();
    if (!v.registerId) { this.error.set(this.i18n.t('reg.pickRegister')); return; }
    this.run(() => this.api.open(v.registerId, Number(v.openingFloat) || 0), 'reg.opened', (s) => this.mine.set(s));
  }
  protected openDialog(d: Dialog): void {
    this.error.set('');
    this.moveForm.reset({ amount: 0, reason: '' });
    this.closeForm.reset({ countedCash: 0, notes: '' });
    this.reviewForm.reset({ note: '' });
    this.dialog.set(d);
  }
  protected submitMove(): void {
    const s = this.mine();
    const v = this.moveForm.getRawValue();
    if (!s || !(Number(v.amount) > 0) || !v.reason.trim()) { this.error.set(this.i18n.t('reg.moveIncomplete')); return; }
    this.run(() => this.api.movement(s.summary.id, this.dialog() === 'in' ? 'PAID_IN' : 'PAID_OUT', Number(v.amount), v.reason.trim()),
      'common.saved', (r) => this.mine.set(r));
  }
  protected submitClose(): void {
    const s = this.mine();
    const v = this.closeForm.getRawValue();
    if (!s || Number(v.countedCash) < 0) { return; }
    this.run(() => this.api.close(s.summary.id, Number(v.countedCash), v.notes.trim() || null), 'reg.closed', (r) => {
      this.mine.set(null);
      this.detail.set(r);
    });
  }
  protected submitReview(): void {
    const d = this.detail();
    if (!d) { return; }
    this.run(() => this.api.review(d.summary.id, this.reviewForm.getRawValue().note.trim() || null), 'reg.reviewed', (r) => this.detail.set(r));
  }

  // ---- manage ----
  protected addRegister(): void {
    const name = this.registerForm.getRawValue().name.trim();
    if (!name) { return; }
    this.api.createRegister(name).subscribe({
      next: () => { this.registerForm.reset({ name: '' }); this.api.registers().subscribe((r) => this.registers.set(r)); },
      error: (e: unknown) => this.error.set(errorText(e, this.i18n)),
    });
  }
  protected toggleRegister(r: CashRegister): void {
    this.api.updateRegister(r.id, r.name, !r.active).subscribe({
      next: () => this.api.registers().subscribe((x) => this.registers.set(x)),
      error: (e: unknown) => this.error.set(errorText(e, this.i18n)),
    });
  }
  protected saveSettings(): void {
    const v = this.settingsForm.getRawValue();
    this.api.saveSettings({ requireShiftForCash: v.requireShiftForCash, varianceTolerance: Number(v.varianceTolerance) || 0 }).subscribe({
      next: (s) => { this.settings.set(s); this.toast.success(this.i18n.t('common.saved')); },
      error: (e: unknown) => this.error.set(errorText(e, this.i18n)),
    });
  }
}
