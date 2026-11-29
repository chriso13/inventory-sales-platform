import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { Router } from '@angular/router';
import { AuthService } from '../../../core/services/auth.service';
import { CustomerService } from '../../../core/services/customer.service';
import { InventoryService } from '../../../core/services/inventory.service';
import { I18nService } from '../../../core/services/i18n.service';
import { SalesService } from '../../../core/services/sales.service';
import { ToastService } from '../../../core/services/toast.service';
import { debounce } from '../../../core/services/debounce';
import { errorText } from '../../../core/services/error.util';
import { CatalogItem, CustomerDto } from '../../../core/models/models';
import { TranslatePipe } from '../../../core/pipes/translate.pipe';
import { MoneyPipe } from '../../../core/pipes/format.pipes';
import { ProductThumb } from '../../../shared/product-thumb/product-thumb';
import { Icon } from '../../../shared/icon/icon';

type SaleUnit = 'UNIT' | 'CASE';
const PAGE_SIZE = 48;
interface CartLine { item: CatalogItem; unit: SaleUnit; quantity: number; }

/** Point of sale: pick products on the left, review the cart on the right (a slide-up sheet on phones). */
@Component({
  selector: 'app-pos',
  imports: [TranslatePipe, MoneyPipe, Icon, ProductThumb],
  templateUrl: './pos.html',
  styleUrl: './pos.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class Pos {
  private readonly sales = inject(SalesService);
  private readonly customers = inject(CustomerService);
  private readonly inventory = inject(InventoryService);
  private readonly router = inject(Router);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nService);
  protected readonly auth = inject(AuthService);

  protected readonly catalog = signal<CatalogItem[]>([]);
  protected readonly loading = signal(false);
  /** A full page came back, so there may be more products to show. */
  protected readonly hasMore = signal(false);
  private page = 0;
  /** Units that can be sold right now (on hand minus reserved) per product; empty when the user may not see inventory. */
  protected readonly stock = signal<Record<string, number>>({});
  /** Cases that can be sold right now per wholesale product. */
  protected readonly caseStock = signal<Record<string, number>>({});
  protected readonly cart = signal<CartLine[]>([]);
  protected readonly cartOpen = signal(false);
  protected readonly discount = signal(0);
  protected readonly notes = signal('');
  protected readonly customer = signal<CustomerDto | null>(null);
  protected readonly customerResults = signal<CustomerDto[]>([]);
  protected readonly busy = signal(false);
  protected readonly error = signal('');

  protected readonly canPickCustomer = this.auth.has('CUSTOMER_VIEW');
  protected readonly count = computed(() => this.cart().reduce((n, l) => n + l.quantity, 0));
  protected readonly subtotal = computed(() => this.round(this.cart().reduce((a, l) => a + this.unitPrice(l) * l.quantity, 0)));
  protected readonly discountApplied = computed(() => Math.min(Math.max(this.discount(), 0), this.subtotal()));
  protected readonly total = computed(() => this.round(this.subtotal() - this.discountApplied()));

  private query = '';

  protected readonly search = debounce((v: string) => { this.query = v.trim(); this.loadCatalog(); }, 250);
  protected readonly searchCustomer = debounce((v: string) => {
    if (v.trim().length < 2) { this.customerResults.set([]); return; }
    this.customers.search({ q: v.trim(), active: true, size: 6 }).subscribe((p) => this.customerResults.set(p.items));
  }, 300);

  constructor() { this.loadCatalog(); }

  /** Enter in the search box: a scanner types the code and presses Enter, so add the exact match. */
  protected onEnter(input: HTMLInputElement): void {
    const code = input.value.trim().toLowerCase();
    if (!code) { return; }
    const exact = this.catalog().find((c) => c.sku.toLowerCase() === code || (c.barcode ?? '').toLowerCase() === code);
    const match = exact ?? (this.catalog().length === 1 ? this.catalog()[0] : undefined);
    if (match) { this.add(match, this.byCase(match) && this.available(match, 'CASE') !== 0 ? 'CASE' : 'UNIT'); input.value = ''; this.query = ''; this.loadCatalog(); }
  }

  /** Unit price for the quantity in the cart: the cheapest quantity break reached (prices already reflect the customer). */
  protected unitPrice(l: CartLine): number {
    if (l.unit === 'CASE') { return l.item.casePrice ?? 0; }   // a case has one price: no customer level or quantity breaks
    let price = l.item.sellingPrice;
    for (const t of l.item.tiers ?? []) {
      if (l.quantity >= t.minQuantity && t.unitPrice < price) { price = t.unitPrice; }
    }
    return price;
  }

  /** Available units for a product, or null when unknown. */
  protected available(item: CatalogItem, unit: SaleUnit = 'UNIT'): number | null {
    const n = (unit === 'CASE' ? this.caseStock() : this.stock())[item.productId];
    return n === undefined ? null : n;
  }

  /** A wholesale product that can be sold by the case as well as by the unit. */
  protected byCase(item: CatalogItem): boolean {
    return item.casePrice != null && (item.unitsPerCase ?? 0) >= 2;
  }

  /** Largest quantity allowed for a line (stock when known). */
  private limit(item: CatalogItem, unit: SaleUnit): number { return this.available(item, unit) ?? 100000; }

  protected add(item: CatalogItem, unit: SaleUnit = 'UNIT'): void {
    const inCart = this.cart().find((l) => l.item.productId === item.productId && l.unit === unit)?.quantity ?? 0;
    if (inCart + 1 > this.limit(item, unit)) { this.toast.error(this.i18n.t('pos.maxStock', { n: this.limit(item, unit) })); return; }
    this.cart.update((c) => {
      const i = c.findIndex((l) => l.item.productId === item.productId && l.unit === unit);
      if (i < 0) { return [...c, { item, unit, quantity: 1 }]; }
      return c.map((l, k) => (k === i ? { ...l, quantity: l.quantity + 1 } : l));
    });
  }

  protected setQty(line: CartLine, q: number): void {
    const qty = Math.floor(Number.isFinite(q) ? q : 1);
    if (qty <= 0) { this.remove(line); return; }
    const max = this.limit(line.item, line.unit);
    if (qty > max) { this.toast.error(this.i18n.t('pos.maxStock', { n: max })); }
    this.cart.update((c) => c.map((l) => (l === line ? { ...l, quantity: Math.min(qty, max) } : l)));
  }

  protected remove(line: CartLine): void { this.cart.update((c) => c.filter((l) => l !== line)); }

  protected clear(): void {
    this.cart.set([]); this.discount.set(0); this.notes.set(''); this.customer.set(null); this.cartOpen.set(false); this.loadCatalog();
  }

  protected pick(c: CustomerDto): void { this.customer.set(c); this.customerResults.set([]); this.loadCatalog(true); }

  protected unpick(): void { this.customer.set(null); this.loadCatalog(true); }

  protected setDiscount(v: string): void { this.discount.set(Math.max(0, Number(v) || 0)); }

  protected checkout(): void {
    if (this.cart().length === 0 || this.busy()) { return; }
    this.busy.set(true);
    this.error.set('');
    this.sales.create({
      customerId: this.customer()?.id ?? null,
      items: this.cart().map((l) => ({ productId: l.item.productId, quantity: l.quantity, unit: l.unit })),
      discountAmount: this.discountApplied(),
      notes: this.notes().trim() || null,
    }).subscribe({
      next: (sale) => {
        this.busy.set(false);
        this.toast.success(this.i18n.t('pos.created', { n: sale.saleNumber }));
        this.clear();
        this.loadStock();
        void this.router.navigate(['/sales', sale.id]);
      },
      error: (e: unknown) => { this.busy.set(false); this.error.set(errorText(e, this.i18n)); },
    });
  }

  /** Prices depend on the customer's price level, so the catalog is reloaded when the customer changes. */
  private loadCatalog(reprice = false): void {
    this.loading.set(true);
    this.page = 0;
    this.sales.catalog(this.query, this.customer()?.id, 0, PAGE_SIZE).subscribe({
      next: (c) => {
        this.catalog.set(c);
        this.hasMore.set(c.length >= PAGE_SIZE);
        this.loading.set(false);
        this.loadStock();
        if (reprice && this.cart().length > 0) { this.repriceCart(); }
      },
      error: (e: unknown) => { this.loading.set(false); this.toast.error(errorText(e, this.i18n)); },
    });
  }

  /** Appends the next page of products to the list. */
  protected loadMore(): void {
    if (this.loading()) { return; }
    this.loading.set(true);
    this.sales.catalog(this.query, this.customer()?.id, this.page + 1, PAGE_SIZE).subscribe({
      next: (c) => {
        this.page += 1;
        const known = new Set(this.catalog().map((x) => x.productId));
        this.catalog.update((cur) => [...cur, ...c.filter((x) => !known.has(x.productId))]);
        this.hasMore.set(c.length >= PAGE_SIZE);
        this.loading.set(false);
      },
      error: (e: unknown) => { this.loading.set(false); this.toast.error(errorText(e, this.i18n)); },
    });
  }

  /** Re-fetch the prices of the products already in the cart for the current customer. */
  private repriceCart(): void {
    const lines = this.cart();
    lines.forEach((l) => {
      this.sales.catalog(l.item.sku, this.customer()?.id).subscribe((found) => {
        const fresh = found.find((f) => f.productId === l.item.productId);
        if (fresh) { this.cart.update((c) => c.map((x) => (x.item.productId === fresh.productId ? { ...x, item: fresh } : x))); }
      });
    });
  }

  /** Stock comes from the inventory service; sales roles without INVENTORY_VIEW simply do not see it. */
  private loadStock(): void {
    if (!this.auth.has('INVENTORY_VIEW')) { return; }
    this.inventory.items({ q: this.query || undefined, size: 500 }).subscribe({
      next: (p) => {
        this.stock.set(Object.fromEntries(p.items.map((i) => [i.productId, i.availableQuantity])));
        this.caseStock.set(Object.fromEntries(p.items.filter((i) => i.productType === 'WHOLESALE').map((i) => [i.productId, i.caseAvailable])));
      },
      error: () => { this.stock.set({}); this.caseStock.set({}); },
    });
  }

  private round(n: number): number { return Math.round(n * 100) / 100; }
}
