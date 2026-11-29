import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { of, throwError } from 'rxjs';
import { AuthService } from '../../../core/services/auth.service';
import { CustomerService } from '../../../core/services/customer.service';
import { InventoryService } from '../../../core/services/inventory.service';
import { SalesService } from '../../../core/services/sales.service';
import { CatalogItem } from '../../../core/models/models';
import { i18nStub } from '../../../../testing/stubs';
import { Pos } from './pos';

const item = (n: number, price: number): CatalogItem => ({ productId: `p${n}`, sku: `SKU-${n}`, barcode: `600${n}`, name: `Item ${n}`, sellingPrice: price });
const A = item(1, 9.99);
const B = item(2, 5);

describe('Pos', () => {
  let sales: { catalog: ReturnType<typeof vi.fn>; create: ReturnType<typeof vi.fn> };

  function make() {
    const f = TestBed.createComponent(Pos);
    f.detectChanges();
    // protected members are reachable at run time
    return { f, c: f.componentInstance as unknown as Record<string, any> };
  }

  beforeEach(() => {
    sales = { catalog: vi.fn().mockReturnValue(of([A, B])), create: vi.fn() };
    TestBed.configureTestingModule({
      providers: [
        i18nStub,
        provideRouter([]),
        { provide: SalesService, useValue: sales },
        { provide: InventoryService, useValue: { items: () => of({ items: [] }) } },
        { provide: CustomerService, useValue: { search: () => of({ items: [] }) } },
        { provide: AuthService, useValue: { has: () => true } },
      ],
    });
  });

  it('loads the catalog on start', () => {
    const { c } = make();
    expect(sales.catalog).toHaveBeenCalledWith('', undefined, 0, 48);
    expect(c['catalog']().length).toBe(2);
  });

  it('uses the cheapest quantity break reached', () => {
    const { c } = make();
    const tiered: CatalogItem = { ...A, sellingPrice: 10, tiers: [{ minQuantity: 10, unitPrice: 8 }] };
    c['add'](tiered);
    c['setQty'](c['cart']()[0], 10);
    expect(c['subtotal']()).toBe(80);
  });

  it('adds items, merges repeats and computes totals to the cent', () => {
    const { c } = make();
    c['add'](A); c['add'](A); c['add'](B);
    expect(c['cart']().length).toBe(2);
    expect(c['count']()).toBe(3);
    expect(c['subtotal']()).toBe(24.98);
    expect(c['total']()).toBe(24.98);
  });

  it('changes quantity and removes a line at zero', () => {
    const { c } = make();
    c['add'](A);
    const line = c['cart']()[0];
    c['setQty'](line, 5);
    expect(c['count']()).toBe(5);
    c['setQty'](c['cart']()[0], 0);
    expect(c['cart']().length).toBe(0);
  });

  it('never lets the discount exceed the subtotal or go negative', () => {
    const { c } = make();
    c['add'](B);
    c['setDiscount']('100');
    expect(c['discountApplied']()).toBe(5);
    expect(c['total']()).toBe(0);
    c['setDiscount']('-3');
    expect(c['discountApplied']()).toBe(0);
  });

  it('scanner: Enter adds the exact barcode match and clears the box', () => {
    const { c } = make();
    const input = document.createElement('input');
    input.value = '6002';
    c['onEnter'](input);
    expect(c['cart']()[0].item.productId).toBe('p2');
    expect(input.value).toBe('');
  });

  it('checkout sends the cart, then clears it and opens the sale', () => {
    sales.create.mockReturnValue(of({ id: 's1', saleNumber: 'S-1' }));
    const { c } = make();
    const nav = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    c['add'](A); c['add'](A);
    c['setDiscount']('2');
    c['notes'].set(' hello ');
    c['checkout']();
    expect(sales.create).toHaveBeenCalledWith({
      customerId: null, items: [{ productId: 'p1', quantity: 2 }], discountAmount: 2, notes: 'hello',
    });
    expect(c['cart']().length).toBe(0);
    expect(nav).toHaveBeenCalledWith(['/sales', 's1']);
  });

  it('checkout keeps the cart and shows the error when the server refuses', () => {
    sales.create.mockReturnValue(throwError(() => ({ status: 409, code: 'X', message: 'No stock' })));
    const { c } = make();
    c['add'](A);
    c['checkout']();
    expect(c['cart']().length).toBe(1);
    expect(c['error']()).toBe('No stock');
    expect(c['busy']()).toBe(false);
  });

  it('does nothing when the cart is empty', () => {
    const { c } = make();
    c['checkout']();
    expect(sales.create).not.toHaveBeenCalled();
  });
});
