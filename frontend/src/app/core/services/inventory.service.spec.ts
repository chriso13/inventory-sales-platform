import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { environment } from '../../../environments/environment';
import { InventoryService } from './inventory.service';

const API = `${environment.apiUrl}/api/v1/inventory/transfers`;

describe('InventoryService transfers', () => {
  let svc: InventoryService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    svc = TestBed.inject(InventoryService);
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  it('requests a transfer', () => {
    const body = { toBranchId: 'b2', notes: null, items: [{ productId: 'p1', quantity: 3 }] };
    svc.requestTransfer(body).subscribe();
    const req = http.expectOne({ method: 'POST', url: API });
    expect(req.request.body).toEqual(body);
    req.flush({});
  });

  it('confirms receipt with the quantities that arrived', () => {
    svc.receiveTransfer('t1', [{ productId: 'p1', receivedQuantity: 2 }]).subscribe();
    const req = http.expectOne({ method: 'POST', url: `${API}/t1/receive` });
    expect(req.request.body).toEqual({ items: [{ productId: 'p1', receivedQuantity: 2 }] });
    req.flush({});
  });

  it('takes everything as received when no quantities are given', () => {
    svc.receiveTransfer('t1').subscribe();
    const req = http.expectOne({ method: 'POST', url: `${API}/t1/receive` });
    expect(req.request.body).toEqual({});
    req.flush({});
  });

  it('rejects with a reason', () => {
    svc.rejectTransfer('t1', 'no stock to spare').subscribe();
    const req = http.expectOne({ method: 'POST', url: `${API}/t1/reject` });
    expect(req.request.body).toEqual({ reason: 'no stock to spare' });
    req.flush({});
  });
});
