import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { environment } from '../../../environments/environment';
import { CreditService } from './credit.service';

const API = `${environment.apiUrl}/api/v1/credits`;

describe('CreditService', () => {
  let svc: CreditService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    svc = TestBed.inject(CreditService);
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  it('asks the POS balance of a customer', () => {
    svc.balanceOfCustomer('c1').subscribe();
    http.expectOne({ method: 'GET', url: `${API}/accounts/customer/c1/balance` }).flush({});
  });

  it('charges a sale to credit', () => {
    svc.chargeSale('s1').subscribe();
    expect(http.expectOne({ method: 'POST', url: `${API}/purchases` }).request.body).toEqual({ saleId: 's1' });
  });

  it('sends repayments with an idempotency key', () => {
    svc.pay({ accountId: 'a1', amount: 40, full: false, method: 'CASH', checkNumber: null, checkBank: null }, 'key-1').subscribe();
    const req = http.expectOne({ method: 'POST', url: `${API}/payments` });
    expect(req.request.headers.get('Idempotency-Key')).toBe('key-1');
    expect(req.request.body.amount).toBe(40);
  });

  it('changes the limit with a reason and the expiry date', () => {
    svc.setLimit('a1', 300, null, 'Review').subscribe();
    expect(http.expectOne({ method: 'PUT', url: `${API}/accounts/a1/limit` }).request.body)
      .toEqual({ creditLimit: 300, expiresOn: null, reason: 'Review' });
  });

  it('fetches the statement for a period and the CSV as a blob', () => {
    svc.statement('a1', '2026-01-01', '2026-01-31').subscribe();
    const r = http.expectOne((q) => q.url === `${API}/accounts/a1/statement`);
    expect(r.request.params.get('from')).toBe('2026-01-01');
    r.flush({});
    svc.statementCsv('a1').subscribe();
    const c = http.expectOne((q) => q.url === `${API}/accounts/a1/statement.csv`);
    expect(c.request.responseType).toBe('blob');
    c.flush(new Blob(['x']));
  });
});
