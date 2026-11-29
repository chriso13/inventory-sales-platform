import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { AbstractControl, FormBuilder, ReactiveFormsModule, ValidationErrors, Validators } from '@angular/forms';
import { AuthService } from '../../../core/services/auth.service';
import { I18nService } from '../../../core/services/i18n.service';
import { ToastService } from '../../../core/services/toast.service';
import { BranchService } from '../../../core/services/branch.service';
import { UserService } from '../../../core/services/user.service';
import { debounce } from '../../../core/services/debounce';
import { errorText } from '../../../core/services/error.util';
import { Paged, RoleDto, UserAssignment, UserDto } from '../../../core/models/models';
import { TranslatePipe } from '../../../core/pipes/translate.pipe';
import { Icon } from '../../../shared/icon/icon';
import { Modal } from '../../../shared/modal/modal';
import { PageHeader } from '../../../shared/page-header/page-header';
import { Pagination } from '../../../shared/pagination/pagination';
import { StatusBadge } from '../../../shared/status-badge/status-badge';

const EMAIL_RE = /^[A-Za-z0-9._%+-]+@[A-Za-z0-9-]+(\.[A-Za-z0-9-]+)*\.[A-Za-z]{2,}$/;
const PHONE_RE = /^\+?[0-9 ().-]{4,}$/;
const strictEmail = (c: AbstractControl): ValidationErrors | null => (!c.value || EMAIL_RE.test(String(c.value).trim()) ? null : { emailFormat: true });
const phoneFormat = (c: AbstractControl): ValidationErrors | null => (!c.value || PHONE_RE.test(String(c.value).trim()) ? null : { phoneFormat: true });
const passwordPolicy = (c: AbstractControl): ValidationErrors | null => {
  const v = String(c.value ?? '');
  return !v || (/[A-Z]/.test(v) && /[a-z]/.test(v) && /[0-9]/.test(v) && /[^A-Za-z0-9]/.test(v)) ? null : { passwordPolicy: true };
};
const notBlank = (c: AbstractControl): ValidationErrors | null => (typeof c.value === 'string' && c.value.length > 0 && c.value.trim() === '' ? { required: true } : null);

type Dialog = { kind: 'edit'; user: UserDto | null } | { kind: 'roles'; user: UserDto } | { kind: 'password'; user: UserDto } | { kind: 'transfer'; user: UserDto } | null;

@Component({
  selector: 'app-user-list',
  imports: [ReactiveFormsModule, TranslatePipe, Icon, Modal, PageHeader, Pagination, StatusBadge],
  templateUrl: './user-list.html',
  styleUrl: './user-list.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class UserList {
  private readonly api = inject(UserService);
  private readonly fb = inject(FormBuilder);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nService);
  protected readonly auth = inject(AuthService);
  private readonly branchApi = inject(BranchService);
  protected readonly branches = computed(() => this.branchApi.context()?.branches ?? []);
  /** Branch pickers and the Branch column appear only when the business has several branches. */
  protected readonly showBranches = computed(() => this.branchApi.context()?.showBranches ?? false);
  protected readonly history = signal<UserAssignment[]>([]);

  protected readonly data = signal<Paged<UserDto> | null>(null);
  protected readonly roles = signal<RoleDto[]>([]);
  protected readonly loading = signal(true);
  protected readonly dialog = signal<Dialog>(null);
  protected readonly selectedRoles = signal<string[]>([]);
  protected readonly busy = signal(false);
  protected readonly error = signal('');

  private q = '';
  private page = 0;

  protected readonly onSearch = debounce((v: string) => { this.q = v.trim(); this.page = 0; this.load(); }, 300);

  protected readonly form = this.fb.nonNullable.group({
    username: ['', [Validators.required, Validators.minLength(3), Validators.maxLength(50), Validators.pattern(/^[A-Za-z0-9._-]+$/)]],
    email: ['', [Validators.required, Validators.maxLength(254), strictEmail]],
    fullName: ['', [Validators.required, notBlank, Validators.maxLength(120)]],
    phone: ['', [Validators.maxLength(30), phoneFormat]],
    language: ['en'],
    password: [''],
    branchId: [''],
  });
  protected readonly transferForm = this.fb.nonNullable.group({
    branchId: ['', Validators.required],
    reason: [''],
  });
  protected readonly passwordForm = this.fb.nonNullable.group({ password: ['', [Validators.required, Validators.minLength(10), passwordPolicy]] });

  /** True when a control was touched (or the form submitted) and is invalid: drives the red border. */
  protected invalid(name: keyof typeof this.form.controls): boolean {
    const c = this.form.controls[name];
    return c.touched && c.invalid;
  }

  /** Translated message for the first failing rule of a control, or '' when it is fine. */
  protected fieldError(name: keyof typeof this.form.controls): string {
    const c = this.form.controls[name];
    if (!c.touched || !c.errors) { return ''; }
    const e = c.errors;
    const key = e['required'] ? 'users.err.required'
      : e['minlength'] ? (name === 'password' ? 'users.err.passwordMin' : 'users.err.usernameMin')
      : e['maxlength'] ? ({ username: 'users.err.usernameMax', email: 'users.err.emailMax', fullName: 'users.err.fullNameMax', phone: 'users.err.phoneMax' } as Record<string, string>)[name]
      : e['pattern'] ? 'users.err.usernameFormat'
      : e['emailFormat'] ? 'users.err.emailFormat'
      : e['phoneFormat'] ? 'users.err.phoneFormat'
      : e['passwordPolicy'] ? 'users.err.passwordPolicy'
      : '';
    return key ? this.i18n.t(key) : '';
  }

  protected resetPasswordError(): string {
    const c = this.passwordForm.controls.password;
    if (!c.touched || !c.errors) { return ''; }
    return this.i18n.t(c.errors['required'] ? 'users.err.required' : c.errors['minlength'] ? 'users.err.passwordMin' : 'users.err.passwordPolicy');
  }

  constructor() {
    this.load();
    if (!this.branchApi.context()) { this.branchApi.loadContext().subscribe({ error: () => undefined }); }
    this.api.roles().subscribe({ next: (r) => this.roles.set(r), error: () => undefined });
  }

  protected goTo(p: number): void { this.page = p; this.load(); }

  protected openEdit(u: UserDto | null): void {
    this.error.set('');
    this.dialog.set({ kind: 'edit', user: u });
    this.selectedRoles.set(u ? [...u.roles] : []);
    if (u) {
      this.form.reset({ username: u.username, email: u.email, fullName: u.fullName, phone: u.phone ?? '', language: u.language, password: '', branchId: u.branchId });
      this.form.controls.username.disable();
      this.form.controls.password.clearValidators();
      this.form.controls.branchId.clearValidators();
      this.form.controls.branchId.updateValueAndValidity();
      this.form.controls.password.updateValueAndValidity();
    } else {
      this.form.controls.username.enable();
      this.form.controls.password.setValidators([Validators.required, Validators.minLength(10), passwordPolicy]);
      this.form.controls.branchId.setValidators(this.showBranches() ? [Validators.required] : []);
      this.form.controls.branchId.updateValueAndValidity();
      this.form.reset({ username: '', email: '', fullName: '', phone: '', language: 'en', password: '', branchId: '' });
      this.form.controls.password.updateValueAndValidity();
    }
  }

  protected openRoles(u: UserDto): void { this.error.set(''); this.selectedRoles.set([...u.roles]); this.dialog.set({ kind: 'roles', user: u }); }
  protected branchName(id: string): string { return this.branches().find((b) => b.id === id)?.name ?? ''; }

  protected openTransfer(u: UserDto): void {
    this.error.set('');
    this.history.set([]);
    this.transferForm.reset({ branchId: '', reason: '' });
    this.dialog.set({ kind: 'transfer', user: u });
    this.api.assignments(u.id).subscribe({ next: (h) => this.history.set(h), error: () => undefined });
  }

  protected saveTransfer(): void {
    const d = this.dialog();
    if (!d || d.kind !== 'transfer') { return; }
    if (this.transferForm.invalid) { this.transferForm.markAllAsTouched(); return; }
    const v = this.transferForm.getRawValue();
    this.busy.set(true);
    this.api.transfer(d.user.id, v.branchId, v.reason.trim() || null).subscribe({
      next: () => { this.busy.set(false); this.dialog.set(null); this.toast.success(this.i18n.t('users.transferred')); this.load(); },
      error: (e: unknown) => { this.busy.set(false); this.error.set(errorText(e, this.i18n)); },
    });
  }

  protected openPassword(u: UserDto): void { this.error.set(''); this.passwordForm.reset({ password: '' }); this.dialog.set({ kind: 'password', user: u }); }

  /** Random temporary password that satisfies the password policy (upper, lower, digit, symbol). */
  protected generatePassword(): void {
    const pick = (set: string) => set[crypto.getRandomValues(new Uint32Array(1))[0] % set.length];
    const all = 'ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789';
    const chars = [pick('ABCDEFGHJKLMNPQRSTUVWXYZ'), pick('abcdefghijkmnopqrstuvwxyz'), pick('23456789'), pick('#$%&*+-=?@')];
    while (chars.length < 14) { chars.push(pick(all)); }
    for (let i = chars.length - 1; i > 0; i--) { const j = crypto.getRandomValues(new Uint32Array(1))[0] % (i + 1); [chars[i], chars[j]] = [chars[j], chars[i]]; }
    this.form.controls.password.setValue(chars.join(''));
    this.form.controls.password.markAsTouched();
  }

  protected toggleRole(name: string): void {
    this.selectedRoles.update((l) => (l.includes(name) ? l.filter((x) => x !== name) : [...l, name]));
  }

  protected toggleStatus(u: UserDto): void {
    this.api.setStatus(u.id, !u.active).subscribe({
      next: () => { this.toast.success(this.i18n.t('common.saved')); this.load(); },
      error: (e: unknown) => this.toast.error(errorText(e, this.i18n)),
    });
  }

  protected saveUser(): void {
    const d = this.dialog();
    if (!d || d.kind !== 'edit') { return; }
    if (this.form.invalid) { this.form.markAllAsTouched(); this.error.set(this.i18n.t('users.err.fixBelow')); return; }
    const v = this.form.getRawValue();
    const phone = v.phone.trim() || null;
    this.busy.set(true);
    this.error.set('');
    const call = d.user
      ? this.api.update(d.user.id, { email: v.email.trim(), fullName: v.fullName.trim(), phone, language: v.language })
      : this.api.create({ username: v.username.trim(), email: v.email.trim(), fullName: v.fullName.trim(), phone, language: v.language, roles: this.selectedRoles(), password: v.password, ...(v.branchId ? { branchId: v.branchId } : {}) });
    call.subscribe({
      next: () => { this.busy.set(false); this.dialog.set(null); this.toast.success(this.i18n.t(d.user ? 'common.saved' : 'users.created')); this.load(); },
      error: (e: unknown) => { this.busy.set(false); this.error.set(errorText(e, this.i18n)); },
    });
  }

  protected saveRoles(): void {
    const d = this.dialog();
    if (!d || d.kind !== 'roles') { return; }
    this.busy.set(true);
    this.api.setRoles(d.user.id, this.selectedRoles()).subscribe({
      next: () => { this.busy.set(false); this.dialog.set(null); this.toast.success(this.i18n.t('common.saved')); this.load(); },
      error: (e: unknown) => { this.busy.set(false); this.error.set(errorText(e, this.i18n)); },
    });
  }

  protected savePassword(): void {
    const d = this.dialog();
    if (!d || d.kind !== 'password') { return; }
    if (this.passwordForm.invalid) { this.passwordForm.markAllAsTouched(); return; }
    this.busy.set(true);
    this.api.resetPassword(d.user.id, this.passwordForm.getRawValue().password).subscribe({
      next: () => { this.busy.set(false); this.dialog.set(null); this.toast.success(this.i18n.t('users.passwordReset')); },
      error: (e: unknown) => { this.busy.set(false); this.error.set(errorText(e, this.i18n)); },
    });
  }

  private load(): void {
    this.loading.set(true);
    this.api.list({ q: this.q, page: this.page, size: 20 }).subscribe({
      next: (d) => { this.data.set(d); this.loading.set(false); },
      error: (e: unknown) => { this.loading.set(false); this.toast.error(errorText(e, this.i18n)); },
    });
  }
}
