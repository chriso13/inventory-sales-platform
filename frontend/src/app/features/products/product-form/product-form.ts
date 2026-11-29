import { ChangeDetectionStrategy, Component, effect, inject, input, signal } from '@angular/core';
import { FormBuilder, FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { Observable, defer, retry, throwError, timer } from 'rxjs';
import { Router, RouterLink } from '@angular/router';
import { AuthService } from '../../../core/services/auth.service';
import { I18nService } from '../../../core/services/i18n.service';
import { InventoryService } from '../../../core/services/inventory.service';
import { ProductService } from '../../../core/services/product.service';
import { ToastService } from '../../../core/services/toast.service';
import { errorText } from '../../../core/services/error.util';
import { CategoryDto, ProductDto, ProductRequest, ProductType, SupplierDto } from '../../../core/models/models';
import { TranslatePipe } from '../../../core/pipes/translate.pipe';
import { ProductThumb } from '../../../shared/product-thumb/product-thumb';
import { PageHeader } from '../../../shared/page-header/page-header';

@Component({
  selector: 'app-product-form',
  imports: [ReactiveFormsModule, RouterLink, TranslatePipe, PageHeader, ProductThumb],
  templateUrl: './product-form.html',
  styleUrl: './product-form.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ProductForm {
  /** Route parameter; empty when creating. */
  readonly id = input<string>();

  private readonly fb = inject(FormBuilder);
  private readonly api = inject(ProductService);
  private readonly router = inject(Router);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nService);
  private readonly inventory = inject(InventoryService);
  private readonly auth = inject(AuthService);

  /** Opening stock can only be entered when the product is created and the user may adjust inventory. */
  protected readonly canOpenStock = this.auth.has('INVENTORY_ADJUST') && !!this.auth.branchId();

  protected readonly categories = signal<CategoryDto[]>([]);
  protected readonly suppliers = signal<SupplierDto[]>([]);
  protected readonly busy = signal(false);
  protected readonly loading = signal(false);
  protected readonly error = signal('');

  protected readonly form = this.fb.nonNullable.group({
    sku: ['', [Validators.required, Validators.pattern(/^[A-Za-z0-9][A-Za-z0-9._-]{1,39}$/)]],
    barcode: ['', [Validators.minLength(4), Validators.maxLength(48), Validators.pattern(/^[A-Za-z0-9-]*$/)]],
    name: ['', [Validators.required, Validators.maxLength(200)]],
    description: ['', Validators.maxLength(2000)],
    categoryId: ['', Validators.required],
    supplierId: [''],
    productType: ['RETAIL' as ProductType],
    // per single unit; for a wholesale product they are optional (default: case value / units per case)
    purchasePrice: [null as number | null, [Validators.required, Validators.min(0)]],
    sellingPrice: [null as number | null, [Validators.required, Validators.min(0)]],
    // wholesale only: per case
    unitsPerCase: [null as number | null],
    casePrice: [null as number | null],
    caseCost: [null as number | null],
    openingStock: [0, [Validators.min(0)]],
    imageUrl: ['', [Validators.required, Validators.maxLength(500), Validators.pattern(/^\s*(https?:\/\/|data:image\/)\S+$/i)]],
    wholesalePrice: [null as number | null, Validators.min(0)],
    tiers: this.fb.nonNullable.array<FormGroup<{ minQuantity: FormControl<number>; unitPrice: FormControl<number> }>>([]),
  });

  protected addTier(minQuantity = 10, unitPrice = 0): void {
    this.form.controls.tiers.push(this.fb.nonNullable.group({
      minQuantity: [minQuantity, [Validators.required, Validators.min(2)]],
      unitPrice: [unitPrice, [Validators.required, Validators.min(0)]],
    }));
  }

  protected removeTier(i: number): void { this.form.controls.tiers.removeAt(i); }

  protected isWholesale(): boolean { return this.form.controls.productType.value === 'WHOLESALE'; }

  /** Required fields depend on the type: retail needs the unit price and cost, wholesale the case data. */
  private applyType(type: ProductType): void {
    const c = this.form.controls;
    const money = [Validators.min(0)];
    if (type === 'WHOLESALE') {
      c.unitsPerCase.setValidators([Validators.required, Validators.min(2), Validators.max(100000), Validators.pattern(/^[0-9]+$/)]);
      c.casePrice.setValidators([Validators.required, ...money]);
      c.caseCost.setValidators([Validators.required, ...money]);
      c.purchasePrice.setValidators(money);
      c.sellingPrice.setValidators(money);
    } else {
      c.unitsPerCase.setValidators([]);
      c.casePrice.setValidators([]);
      c.caseCost.setValidators([]);
      c.purchasePrice.setValidators([Validators.required, ...money]);
      c.sellingPrice.setValidators([Validators.required, ...money]);
    }
    Object.values(c).forEach((x) => x.updateValueAndValidity({ emitEvent: false }));
  }

  /** What the per-unit cost and price become when left empty (case value / units per case). */
  protected unitDefault(kind: 'cost' | 'price'): number | null {
    const v = this.form.getRawValue();
    const base = kind === 'cost' ? v.caseCost : v.casePrice;
    const n = Number(v.unitsPerCase);
    if (base === null || (base as unknown) === '' || !Number.isFinite(n) || n < 2) { return null; }
    return Math.round((Number(base) / n) * 100) / 100;
  }

  protected openingUnits(): number {
    const v = this.form.getRawValue();
    return Math.max(0, Number(v.openingStock) || 0) * Math.max(0, Number(v.unitsPerCase) || 0);
  }

  constructor() {
    this.applyType('RETAIL');
    this.form.controls.productType.valueChanges.subscribe((t) => this.applyType(t));
    this.api.categories().subscribe((c) => this.categories.set(c.filter((x) => x.active)));
    this.api.suppliers().subscribe((s) => this.suppliers.set(s.filter((x) => x.active)));
    effect(() => {
      const id = this.id();
      if (!id) { return; }
      this.loading.set(true);
      this.form.controls.sku.disable();
      this.form.controls.productType.disable();          // the type cannot change after creation (stock already depends on it)
      this.form.controls.openingStock.disable();
      this.api.get(id).subscribe({
        next: (p) => {
          this.applyType(p.productType ?? 'RETAIL');
          this.form.patchValue({
            productType: p.productType ?? 'RETAIL', unitsPerCase: p.unitsPerCase, casePrice: p.casePrice, caseCost: p.caseCost,
            sku: p.sku, barcode: p.barcode ?? '', name: p.name, description: p.description ?? '', categoryId: p.categoryId,
            supplierId: p.supplierId ?? '', purchasePrice: p.purchasePrice, sellingPrice: p.sellingPrice, imageUrl: p.imageUrl ?? '',
            wholesalePrice: p.wholesalePrice ?? null,
          });
          this.form.controls.tiers.clear();
          (p.priceTiers ?? []).forEach((t) => this.addTier(t.minQuantity, t.unitPrice));
          this.loading.set(false);
        },
        error: (e: unknown) => { this.loading.set(false); this.error.set(errorText(e, this.i18n)); },
      });
    });
  }

  protected invalid(name: keyof typeof this.form.controls): boolean {
    const c = this.form.controls[name];
    return c.touched && c.invalid;
  }

  protected save(): void {
    if (this.form.invalid) { this.form.markAllAsTouched(); return; }
    const v = this.form.getRawValue();
    const wholesale = v.productType === 'WHOLESALE';
    const num = (x: unknown): number | null => (x === null || x === undefined || (x as string) === '' ? null : Number(x));
    const body: ProductRequest = {
      barcode: v.barcode.trim() || null,
      name: v.name.trim(),
      description: v.description.trim() || null,
      categoryId: v.categoryId,
      supplierId: v.supplierId || null,
      purchasePrice: num(v.purchasePrice),
      sellingPrice: num(v.sellingPrice),
      imageUrl: v.imageUrl.trim() || null,
      wholesalePrice: num(v.wholesalePrice),
      priceTiers: v.tiers.map((t) => ({ minQuantity: Number(t.minQuantity), unitPrice: Number(t.unitPrice) })),
      unitsPerCase: wholesale ? num(v.unitsPerCase) : null,
      casePrice: wholesale ? num(v.casePrice) : null,
      caseCost: wholesale ? num(v.caseCost) : null,
    };
    this.busy.set(true);
    this.error.set('');
    const id = this.id();
    const opening = !id && this.canOpenStock ? Math.floor(Number(v.openingStock) || 0) : 0;
    const call = id ? this.api.update(id, body) : this.api.create({ ...body, sku: v.sku.trim(), productType: v.productType });
    call.subscribe({
      next: (p) => {
        if (opening > 0) { this.addOpeningStock(p, opening, wholesale, Number(wholesale ? v.caseCost : (v.purchasePrice ?? 0))); } else { this.done(); }
      },
      error: (e: unknown) => { this.busy.set(false); this.error.set(errorText(e, this.i18n)); },
    });
  }

  /**
   * The stock record of a new product is created by an event a moment after the product itself, so the first
   * attempt can answer "not found yet": try again for a few seconds before giving up.
   */
  private addOpeningStock(p: ProductDto, qty: number, wholesale: boolean, cost: number): void {
    const attempt: Observable<unknown> = defer(() => wholesale
      ? this.inventory.caseStockIn({ productId: p.id, cases: qty, caseCost: cost, reference: 'Opening stock' })
      : this.inventory.stockIn({ productId: p.id, quantity: qty, unitCost: cost, reference: 'Opening stock' }));
    attempt.pipe(retry({
      count: 8,
      delay: (e: { status?: number }) => (e?.status === 404 ? timer(1000) : throwError(() => e)),
    })).subscribe({
      next: () => this.done(),
      error: () => {
        this.toast.error(this.i18n.t('products.openingStockFailed'));
        this.done(false);
      },
    });
  }

  private done(ok = true): void {
    this.busy.set(false);
    if (ok) { this.toast.success(this.i18n.t('common.saved')); }
    void this.router.navigateByUrl('/products');
  }
}
