import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { switchMap } from 'rxjs';
import { I18nService } from '../../../core/services/i18n.service';
import { ToastService } from '../../../core/services/toast.service';
import { UserService } from '../../../core/services/user.service';
import { errorText } from '../../../core/services/error.util';
import { PermissionDto, RoleDto } from '../../../core/models/models';
import { TranslatePipe } from '../../../core/pipes/translate.pipe';
import { ConfirmDialog } from '../../../shared/confirm-dialog/confirm-dialog';
import { Icon } from '../../../shared/icon/icon';
import { Modal } from '../../../shared/modal/modal';
import { PageHeader } from '../../../shared/page-header/page-header';

@Component({
  selector: 'app-role-list',
  imports: [ReactiveFormsModule, TranslatePipe, ConfirmDialog, Icon, Modal, PageHeader],
  templateUrl: './role-list.html',
  styleUrl: './role-list.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RoleList {
  private readonly api = inject(UserService);
  private readonly fb = inject(FormBuilder);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nService);

  protected readonly roles = signal<RoleDto[]>([]);
  protected readonly permissions = signal<PermissionDto[]>([]);
  protected readonly loading = signal(true);
  protected readonly editing = signal<RoleDto | 'new' | null>(null);
  protected readonly toDelete = signal<RoleDto | null>(null);
  protected readonly selected = signal<string[]>([]);
  protected readonly busy = signal(false);
  protected readonly error = signal('');

  /** Permissions grouped by module for the editor. */
  protected readonly groups = computed(() => {
    const map = new Map<string, PermissionDto[]>();
    for (const p of this.permissions()) { map.set(p.module, [...(map.get(p.module) ?? []), p]); }
    return [...map.entries()].map(([module, items]) => ({ module, items }));
  });

  protected readonly form = this.fb.nonNullable.group({
    name: ['', [Validators.required, Validators.pattern(/^[A-Z][A-Z0-9_]{2,49}$/)]],
    description: ['', Validators.maxLength(255)],
  });

  constructor() {
    this.load();
    this.api.permissions().subscribe((p) => this.permissions.set(p));
  }

  protected open(r: RoleDto | 'new'): void {
    this.error.set('');
    this.editing.set(r);
    if (r === 'new') { this.form.controls.name.enable(); this.form.reset({ name: '', description: '' }); this.selected.set([]); }
    else { this.form.controls.name.disable(); this.form.reset({ name: r.name, description: r.description ?? '' }); this.selected.set([...r.permissions]); }
  }

  protected toggle(code: string): void {
    this.selected.update((l) => (l.includes(code) ? l.filter((x) => x !== code) : [...l, code]));
  }

  protected toggleGroup(items: PermissionDto[]): void {
    const codes = items.map((i) => i.code);
    const all = codes.every((c) => this.selected().includes(c));
    this.selected.update((l) => (all ? l.filter((x) => !codes.includes(x)) : [...new Set([...l, ...codes])]));
  }

  protected save(): void {
    if (this.form.invalid) { this.form.markAllAsTouched(); return; }
    const e = this.editing();
    const v = this.form.getRawValue();
    const description = v.description.trim() || null;
    this.busy.set(true);
    this.error.set('');
    const perms = this.selected();
    const call = e === 'new'
      ? this.api.createRole({ name: v.name.trim(), description, permissions: perms })
      : e
        ? this.api.updateRole(e.id, description).pipe(switchMap(() => this.api.setRolePermissions(e.id, perms)))
        : null;
    if (!call) { return; }
    call.subscribe({
      next: () => { this.busy.set(false); this.editing.set(null); this.toast.success(this.i18n.t('common.saved')); this.load(); },
      error: (er: unknown) => { this.busy.set(false); this.error.set(errorText(er, this.i18n)); },
    });
  }

  protected remove(): void {
    const r = this.toDelete();
    if (!r) { return; }
    this.busy.set(true);
    this.api.deleteRole(r.id).subscribe({
      next: () => { this.busy.set(false); this.toDelete.set(null); this.toast.success(this.i18n.t('common.deleted')); this.load(); },
      error: (e: unknown) => { this.busy.set(false); this.toDelete.set(null); this.toast.error(errorText(e, this.i18n)); },
    });
  }

  private load(): void {
    this.loading.set(true);
    this.api.roles().subscribe({
      next: (r) => { this.roles.set(r); this.loading.set(false); },
      error: (e: unknown) => { this.loading.set(false); this.toast.error(errorText(e, this.i18n)); },
    });
  }
}
