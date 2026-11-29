import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { I18nService } from '../../../core/services/i18n.service';
import { ProductService } from '../../../core/services/product.service';
import { ToastService } from '../../../core/services/toast.service';
import { errorText } from '../../../core/services/error.util';
import { CategoryDto } from '../../../core/models/models';
import { TranslatePipe } from '../../../core/pipes/translate.pipe';
import { Can } from '../../../shared/can/can';
import { ConfirmDialog } from '../../../shared/confirm-dialog/confirm-dialog';
import { Icon } from '../../../shared/icon/icon';
import { Modal } from '../../../shared/modal/modal';
import { PageHeader } from '../../../shared/page-header/page-header';
import { StatusBadge } from '../../../shared/status-badge/status-badge';

interface Row { cat: CategoryDto; depth: number; parentName: string; }

@Component({
  selector: 'app-category-list',
  imports: [ReactiveFormsModule, RouterLink, TranslatePipe, Can, ConfirmDialog, Icon, Modal, PageHeader, StatusBadge],
  templateUrl: './category-list.html',
  styleUrl: './category-list.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CategoryList {
  private readonly api = inject(ProductService);
  private readonly fb = inject(FormBuilder);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nService);

  protected readonly all = signal<CategoryDto[]>([]);
  protected readonly loading = signal(true);
  protected readonly editing = signal<CategoryDto | 'new' | null>(null);
  protected readonly toDelete = signal<CategoryDto | null>(null);
  protected readonly busy = signal(false);
  protected readonly error = signal('');

  /** Categories ordered as a tree (children right under their parent). */
  protected readonly rows = computed<Row[]>(() => {
    const list = this.all();
    const byParent = new Map<string | null, CategoryDto[]>();
    for (const c of list) {
      const k = c.parentId && list.some((x) => x.id === c.parentId) ? c.parentId : null;
      byParent.set(k, [...(byParent.get(k) ?? []), c]);
    }
    const out: Row[] = [];
    const walk = (parent: string | null, depth: number, parentName: string) => {
      for (const c of (byParent.get(parent) ?? []).sort((a, b) => a.name.localeCompare(b.name))) {
        out.push({ cat: c, depth, parentName });
        walk(c.id, depth + 1, c.name);
      }
    };
    walk(null, 0, '');
    return out;
  });

  protected readonly parentChoices = computed(() => {
    const e = this.editing();
    const self = e && e !== 'new' ? e.id : null;
    return this.rows().filter((r) => r.cat.id !== self && !this.isDescendant(r.cat, self));
  });

  protected readonly form = this.fb.nonNullable.group({
    name: ['', [Validators.required, Validators.maxLength(120)]],
    description: ['', Validators.maxLength(500)],
    parentId: [''],
    active: [true],
  });

  constructor() { this.load(); }

  protected open(c: CategoryDto | 'new'): void {
    this.error.set('');
    this.editing.set(c);
    if (c === 'new') { this.form.reset({ name: '', description: '', parentId: '', active: true }); }
    else { this.form.reset({ name: c.name, description: c.description ?? '', parentId: c.parentId ?? '', active: c.active }); }
  }

  protected save(): void {
    if (this.form.invalid) { this.form.markAllAsTouched(); return; }
    const v = this.form.getRawValue();
    const body = { name: v.name.trim(), description: v.description.trim() || null, parentId: v.parentId || null, active: v.active };
    const e = this.editing();
    this.busy.set(true);
    const call = e && e !== 'new' ? this.api.updateCategory(e.id, body) : this.api.createCategory(body);
    call.subscribe({
      next: () => { this.busy.set(false); this.editing.set(null); this.toast.success(this.i18n.t('common.saved')); this.load(); },
      error: (err: unknown) => { this.busy.set(false); this.error.set(errorText(err, this.i18n)); },
    });
  }

  protected remove(): void {
    const c = this.toDelete();
    if (!c) { return; }
    this.busy.set(true);
    this.api.deleteCategory(c.id).subscribe({
      next: () => { this.busy.set(false); this.toDelete.set(null); this.toast.success(this.i18n.t('common.deleted')); this.load(); },
      error: (err: unknown) => { this.busy.set(false); this.toDelete.set(null); this.toast.error(errorText(err, this.i18n)); },
    });
  }

  private isDescendant(c: CategoryDto, ancestorId: string | null): boolean {
    if (!ancestorId) { return false; }
    let cur: CategoryDto | undefined = c;
    const list = this.all();
    for (let i = 0; i < 20 && cur; i++) {
      if (cur.parentId === ancestorId) { return true; }
      cur = list.find((x) => x.id === cur?.parentId);
    }
    return false;
  }

  private load(): void {
    this.loading.set(true);
    this.api.categories().subscribe({
      next: (c) => { this.all.set(c); this.loading.set(false); },
      error: (e: unknown) => { this.loading.set(false); this.toast.error(errorText(e, this.i18n)); },
    });
  }
}
