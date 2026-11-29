import { ChangeDetectionStrategy, Component, OnInit, computed, inject, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { AuthService } from '../../../core/services/auth.service';
import { BranchService } from '../../../core/services/branch.service';
import { I18nService } from '../../../core/services/i18n.service';
import { InventoryService } from '../../../core/services/inventory.service';
import { ToastService } from '../../../core/services/toast.service';
import { debounce } from '../../../core/services/debounce';
import { errorText } from '../../../core/services/error.util';
import { ConversionDto, Paged, StockItemDto } from '../../../core/models/models';
import { TranslatePipe } from '../../../core/pipes/translate.pipe';
import { DateTimePipe, NumberPipe } from '../../../core/pipes/format.pipes';
import { Icon } from '../../../shared/icon/icon';
import { Modal } from '../../../shared/modal/modal';
import { PageHeader } from '../../../shared/page-header/page-header';
import { Pagination } from '../../../shared/pagination/pagination';

/** A value that is new for every confirmation: sending it again can never convert twice. */
function newKey(): string {
  try { return crypto.randomUUID(); } catch { return `k-${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 12)}`; }
}

/**
 * Wholesale-to-retail conversion: pick a wholesale product, enter the cases, see the retail units before confirming,
 * then confirm. Below it, the history of all conversions with filters. An internal stock transfer: no sale, no purchase.
 */
@Component({
  selector: 'app-conversion-page',
  imports: [RouterLink, TranslatePipe, DateTimePipe, NumberPipe, Icon, Modal, PageHeader, Pagination],
  templateUrl: './conversion-page.html',
  styleUrl: './conversion-page.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ConversionPage implements OnInit {
  /** ?product=<id> from the Inventory list. */
  readonly product = input<string>();

  private readonly api = inject(InventoryService);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nService);
  private readonly branches = inject(BranchService);
  protected readonly auth = inject(AuthService);

  // ---- the conversion form ----
  protected readonly results = signal<StockItemDto[]>([]);
  protected readonly searching = signal(false);
  protected readonly selected = signal<StockItemDto | null>(null);
  protected readonly casesText = signal('');
  protected readonly notes = signal('');
  protected readonly confirming = signal(false);
  protected readonly busy = signal(false);
  protected readonly error = signal('');
  protected readonly last = signal<ConversionDto | null>(null);
  private key: string | null = null;

  protected readonly canConvert = computed(() => this.auth.has('INVENTORY_CONVERT') && !!this.auth.branchId());

  /** Whole number of cases typed by the user, or null while it is empty or not a positive whole number. */
  protected readonly cases = computed<number | null>(() => {
    const s = this.casesText().trim();
    return /^[0-9]+$/.test(s) && Number(s) > 0 ? Number(s) : null;
  });

  /** Why the typed number cannot be converted (empty string = it can, or nothing typed yet). */
  protected readonly casesError = computed(() => {
    const sel = this.selected();
    const s = this.casesText().trim();
    if (!sel || s === '') { return ''; }
    if (this.cases() === null) { return this.i18n.t('conversion.err.whole'); }
    if (this.cases()! > sel.caseOnHand) { return this.i18n.t('conversion.err.tooMany', { n: sel.caseOnHand }); }
    return '';
  });

  protected readonly preview = computed(() => {
    const sel = this.selected();
    const c = this.cases();
    if (!sel || c === null || !sel.unitsPerCase || this.casesError()) { return null; }
    const units = c * sel.unitsPerCase;
    return { cases: c, perCase: sel.unitsPerCase, units, wholesaleAfter: sel.caseOnHand - c, retailBefore: sel.quantityOnHand, retailAfter: sel.quantityOnHand + units };
  });

  // ---- history ----
  protected readonly data = signal<Paged<ConversionDto> | null>(null);
  protected readonly loading = signal(true);
  private q = '';
  private user = '';
  private from = '';
  private to = '';
  protected branchFilter = '';
  private page = 0;

  protected readonly onSearchProduct = debounce((v: string) => this.searchProducts(v.trim()), 300);
  protected readonly onHistoryQ = debounce((v: string) => { this.q = v.trim(); this.page = 0; this.loadHistory(); }, 300);
  protected readonly onHistoryUser = debounce((v: string) => { this.user = v.trim(); this.page = 0; this.loadHistory(); }, 300);

  ngOnInit(): void {
    this.loadHistory();
    if (this.canConvert()) {
      const id = this.product();
      if (id) {
        this.api.item(id).subscribe({
          next: (i) => { if (i.productType === 'WHOLESALE') { this.select(i); } },
          error: () => { /* the product is simply not preselected */ },
        });
      }
      this.searchProducts('');
    }
  }

  protected branchList(): { id: string; name: string }[] { return this.branches.context()?.branches ?? []; }
  protected branchName(id: string): string { return this.branchList().find((b) => b.id === id)?.name ?? id; }

  private searchProducts(q: string): void {
    this.searching.set(true);
    this.api.items({ q, productType: 'WHOLESALE', page: 0, size: 8 }).subscribe({
      next: (d) => { this.results.set(d.items.filter((i) => i.active)); this.searching.set(false); },
      error: (e: unknown) => { this.searching.set(false); this.error.set(errorText(e, this.i18n)); },
    });
  }

  protected select(item: StockItemDto): void {
    this.selected.set(item);
    this.casesText.set('');
    this.error.set('');
    this.last.set(null);
  }

  protected clear(): void { this.selected.set(null); this.casesText.set(''); this.last.set(null); }

  protected openConfirm(): void {
    if (!this.preview()) { return; }
    this.error.set('');
    this.key = newKey();                       // kept until the conversion succeeds or the dialog is cancelled
    this.confirming.set(true);
  }

  protected cancelConfirm(): void {
    if (this.busy()) { return; }
    this.confirming.set(false);
    this.key = null;
  }

  protected confirm(): void {
    const sel = this.selected();
    const p = this.preview();
    if (!sel || !p || this.busy() || !this.key) { return; }   // a second click while the first is running does nothing
    this.busy.set(true);
    this.error.set('');
    this.api.convert({ productId: sel.productId, cases: p.cases, idempotencyKey: this.key, notes: this.notes().trim() || null }).subscribe({
      next: (r) => {
        this.busy.set(false);
        this.confirming.set(false);
        this.key = null;
        this.last.set(r);
        this.casesText.set('');
        this.notes.set('');
        this.toast.success(this.i18n.t('conversion.done', { n: r.unitsAdded }));
        this.api.item(sel.productId).subscribe({ next: (i) => { this.selected.set(i); this.searchProducts(''); } });
        this.page = 0;
        this.loadHistory();
      },
      // the key is kept: pressing Confirm again after a timeout cannot convert twice
      error: (e: unknown) => { this.busy.set(false); this.error.set(errorText(e, this.i18n)); },
    });
  }

  // ---- history filters ----
  protected setFrom(v: string): void { this.from = v; this.page = 0; this.loadHistory(); }
  protected setTo(v: string): void { this.to = v; this.page = 0; this.loadHistory(); }
  protected setBranch(v: string): void { this.branchFilter = v; this.page = 0; this.loadHistory(); }
  protected goTo(p: number): void { this.page = p; this.loadHistory(); }

  private loadHistory(): void {
    this.loading.set(true);
    const from = this.from ? new Date(`${this.from}T00:00:00`).toISOString() : '';
    const to = this.to ? new Date(`${this.to}T23:59:59`).toISOString() : '';
    this.api.conversions({ q: this.q, user: this.user, branchId: this.branchFilter, from, to, page: this.page, size: 15 }).subscribe({
      next: (d) => { this.data.set(d); this.loading.set(false); },
      error: (e: unknown) => { this.loading.set(false); this.toast.error(errorText(e, this.i18n)); },
    });
  }
}
