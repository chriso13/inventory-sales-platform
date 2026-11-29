import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { AuthService } from '../../../core/services/auth.service';
import { I18nService } from '../../../core/services/i18n.service';
import { ProductService } from '../../../core/services/product.service';
import { ToastService } from '../../../core/services/toast.service';
import { debounce } from '../../../core/services/debounce';
import { errorText } from '../../../core/services/error.util';
import { CategoryDto, Paged, ProductDto } from '../../../core/models/models';
import { TranslatePipe } from '../../../core/pipes/translate.pipe';
import { MoneyPipe } from '../../../core/pipes/format.pipes';
import { Can } from '../../../shared/can/can';
import { ConfirmDialog } from '../../../shared/confirm-dialog/confirm-dialog';
import { Icon } from '../../../shared/icon/icon';
import { Modal } from '../../../shared/modal/modal';
import { PageHeader } from '../../../shared/page-header/page-header';
import { ProductThumb } from '../../../shared/product-thumb/product-thumb';
import { Pagination } from '../../../shared/pagination/pagination';
import { StatusBadge } from '../../../shared/status-badge/status-badge';

@Component({
  selector: 'app-product-list',
  imports: [ReactiveFormsModule, RouterLink, TranslatePipe, MoneyPipe, Can, ConfirmDialog, Icon, Modal, PageHeader, Pagination, ProductThumb, StatusBadge],
  templateUrl: './product-list.html',
  styleUrl: './product-list.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ProductList {
  private readonly api = inject(ProductService);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nService);
  protected readonly auth = inject(AuthService);
  private readonly fb = inject(FormBuilder);

  protected readonly data = signal<Paged<ProductDto> | null>(null);
  protected readonly categories = signal<CategoryDto[]>([]);
  protected readonly loading = signal(true);
  protected readonly toDelete = signal<ProductDto | null>(null);
  protected readonly busy = signal(false);
  protected readonly details = signal<ProductDto | null>(null);

  // branch assignment
  protected readonly priceFor = signal<ProductDto | null>(null);
  protected readonly toRemove = signal<ProductDto | null>(null);
  protected readonly catalogOpen = signal(false);
  protected readonly catalog = signal<Paged<ProductDto> | null>(null);
  protected readonly priceForm = this.fb.nonNullable.group({ price: '' });

  private q = '';
  private categoryId = '';
  private status = '';
  private page = 0;

  protected readonly onSearch = debounce((value: string) => { this.q = value.trim(); this.page = 0; this.load(); }, 300);

  constructor() {
    this.api.categories().subscribe((c) => this.categories.set(c));
    this.load();
  }

  protected setCategory(v: string): void { this.categoryId = v; this.page = 0; this.load(); }
  protected setStatus(v: string): void { this.status = v; this.page = 0; this.load(); }
  protected goTo(p: number): void { this.page = p; this.load(); }

  protected toggle(p: ProductDto): void {
    const next = p.status === 'ACTIVE' ? 'INACTIVE' : 'ACTIVE';
    this.api.setStatus(p.id, next).subscribe({
      next: () => { this.toast.success(this.i18n.t('common.saved')); this.load(); },
      error: (e: unknown) => this.toast.error(errorText(e, this.i18n)),
    });
  }

  protected remove(): void {
    const p = this.toDelete();
    if (!p) { return; }
    this.busy.set(true);
    this.api.remove(p.id).subscribe({
      next: () => { this.busy.set(false); this.toDelete.set(null); this.toast.success(this.i18n.t('common.deleted')); this.load(); },
      error: (e: unknown) => { this.busy.set(false); this.toDelete.set(null); this.toast.error(errorText(e, this.i18n)); },
    });
  }

  // ---- branch price and catalogue ----
  protected editPrice(p: ProductDto): void {
    this.priceForm.setValue({ price: p.branchPrice === null ? '' : String(p.branchPrice) });
    this.priceFor.set(p);
  }

  protected savePrice(): void {
    const p = this.priceFor();
    const branch = this.auth.branchId();
    if (!p || !branch) { return; }
    const raw = this.priceForm.getRawValue().price.trim();
    const price = raw === '' ? null : Number(raw);
    if (price !== null && (Number.isNaN(price) || price < 0)) { return; }
    this.busy.set(true);
    this.api.assign(p.id, branch, price).subscribe({
      next: () => { this.busy.set(false); this.priceFor.set(null); this.toast.success(this.i18n.t('common.saved')); this.load(); },
      error: (e: unknown) => { this.busy.set(false); this.toast.error(errorText(e, this.i18n)); },
    });
  }

  protected removeFromBranch(): void {
    const p = this.toRemove();
    const branch = this.auth.branchId();
    if (!p || !branch) { return; }
    this.busy.set(true);
    this.api.unassign(p.id, branch).subscribe({
      next: () => { this.busy.set(false); this.toRemove.set(null); this.toast.success(this.i18n.t('common.saved')); this.load(); },
      error: (e: unknown) => { this.busy.set(false); this.toRemove.set(null); this.toast.error(errorText(e, this.i18n)); },
    });
  }

  protected openCatalog(): void { this.catalogOpen.set(true); this.searchCatalog(''); }
  protected readonly onCatalogSearch = debounce((v: string) => this.searchCatalog(v.trim()), 300);

  protected addToBranch(p: ProductDto): void {
    const branch = this.auth.branchId();
    if (!branch) { return; }
    this.api.assign(p.id, branch, null).subscribe({
      next: () => { this.toast.success(this.i18n.t('products.added')); this.searchCatalog(this.catalogQ); this.load(); },
      error: (e: unknown) => this.toast.error(errorText(e, this.i18n)),
    });
  }

  private catalogQ = '';
  private searchCatalog(q: string): void {
    this.catalogQ = q;
    this.api.catalog({ q, page: 0, size: 20 }).subscribe({
      next: (d) => this.catalog.set(d),
      error: (e: unknown) => this.toast.error(errorText(e, this.i18n)),
    });
  }

  private load(): void {
    this.loading.set(true);
    this.api.search({ q: this.q, categoryId: this.categoryId, status: this.status, page: this.page, size: 20 }).subscribe({
      next: (d) => { this.data.set(d); this.loading.set(false); },
      error: (e: unknown) => { this.loading.set(false); this.toast.error(errorText(e, this.i18n)); },
    });
  }
}
