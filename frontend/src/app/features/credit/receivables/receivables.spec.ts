import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { environment } from '../../../../environments/environment';
import { CreditService } from '../../../core/services/credit.service';

const API = `${environment.apiUrl}/api/v1/credits/receivables`;

describe('CreditService receivables', () => {
  let svc: CreditService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    svc = TestBed.inject(CreditService);
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  it('loads the aging, with an optional date', () => {
    svc.receivablesAging().subscribe();
    http.expectOne({ method: 'GET', url: `${API}/aging` }).flush({});
    svc.receivablesAging('2026-11-12').subscribe();
    http.expectOne((r) => r.url === `${API}/aging` && r.params.get('asOf') === '2026-11-12').flush({});
  });

  it('writes a purchase off with a reason', () => {
    svc.writeOff('p1', 'uncollectable').subscribe();
    const req = http.expectOne({ method: 'POST', url: `${API}/purchases/p1/write-off` });
    expect(req.request.body).toEqual({ reason: 'uncollectable' });
    req.flush({});
  });
});
