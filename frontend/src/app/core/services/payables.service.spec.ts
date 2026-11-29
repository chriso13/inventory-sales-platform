import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { environment } from '../../../environments/environment';
import { PayablesService } from './payables.service';

const API = `${environment.apiUrl}/api/v1/payables`;

describe('PayablesService', () => {
  let svc: PayablesService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    svc = TestBed.inject(PayablesService);
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  it('records a bill', () => {
    const body = { purchaseOrderId: 'o1', supplierId: null, supplierInvoiceNo: 'INV-9', currency: null, invoiceDate: '2026-11-01', dueDate: null, subtotal: 100, tax: 5, notes: null };
    svc.create(body).subscribe();
    const req = http.expectOne({ method: 'POST', url: `${API}/bills` });
    expect(req.request.body).toEqual(body);
    req.flush({});
  });

  it('pays part of a bill', () => {
    svc.pay('b1', { amount: 40, method: 'CASH', paidOn: null, reference: null }).subscribe();
    const req = http.expectOne({ method: 'POST', url: `${API}/bills/b1/payments` });
    expect(req.request.body.amount).toBe(40);
    req.flush({});
  });

  it('voids a payment and a bill with a reason', () => {
    svc.voidPayment('p1', 'typo').subscribe();
    expect(http.expectOne({ method: 'POST', url: `${API}/payments/p1/void` }).request.body).toEqual({ reason: 'typo' });
    svc.voidBill('b1', 'duplicate').subscribe();
    expect(http.expectOne({ method: 'POST', url: `${API}/bills/b1/void` }).request.body).toEqual({ reason: 'duplicate' });
  });

  it('filters overdue bills and loads the aging', () => {
    svc.bills({ overdue: true }).subscribe();
    http.expectOne((r) => r.url === `${API}/bills` && r.params.get('overdue') === 'true').flush({ content: [], totalElements: 0, totalPages: 0, number: 0, size: 20 });
    svc.aging().subscribe();
    http.expectOne({ method: 'GET', url: `${API}/aging` }).flush({ asOf: '2026-11-12', suppliers: [], totals: [] });
  });
});
