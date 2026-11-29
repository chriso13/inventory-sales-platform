import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { environment } from '../../../environments/environment';
import { PurchasingService } from './purchasing.service';

const API = `${environment.apiUrl}/api/v1/purchase-orders`;

describe('PurchasingService', () => {
  let svc: PurchasingService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    svc = TestBed.inject(PurchasingService);
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  it('creates an order', () => {
    const body = { supplierId: 's1', expectedDate: null, notes: null, lines: [{ productId: 'p1', quantity: 2, unitCost: 5 }] };
    svc.create(body).subscribe();
    const req = http.expectOne({ method: 'POST', url: API });
    expect(req.request.body).toEqual(body);
    req.flush({});
  });

  it('approves with an optional comment and rejects with a reason', () => {
    svc.approve('o1', null).subscribe();
    http.expectOne({ method: 'POST', url: `${API}/o1/approve` }).flush({});
    svc.reject('o1', 'too much').subscribe();
    const req = http.expectOne({ method: 'POST', url: `${API}/o1/reject` });
    expect(req.request.body).toEqual({ comment: 'too much' });
    req.flush({});
  });

  it('receives only the lines given', () => {
    svc.receive('o1', null, [{ poLineId: 'l1', quantity: 3 }]).subscribe();
    const req = http.expectOne({ method: 'POST', url: `${API}/o1/receive` });
    expect(req.request.body).toEqual({ notes: null, lines: [{ poLineId: 'l1', quantity: 3 }] });
    req.flush({});
  });

  it('lists with the status filter and skips empty values', () => {
    svc.orders({ status: 'APPROVED', q: undefined, page: 0, size: 20 }).subscribe();
    const req = http.expectOne((r) => r.url === API);
    expect(req.request.params.get('status')).toBe('APPROVED');
    expect(req.request.params.has('q')).toBe(false);
    req.flush({ content: [], page: { totalElements: 0, totalPages: 0, number: 0, size: 20 } });
  });
});
