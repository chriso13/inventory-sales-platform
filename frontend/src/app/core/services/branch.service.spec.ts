import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { environment } from '../../../environments/environment';
import { BranchService } from './branch.service';

const API = `${environment.apiUrl}/api/v1/branches`;

describe('BranchService', () => {
  let svc: BranchService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    svc = TestBed.inject(BranchService);
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  it('keeps the context in a signal so screens can hide branch pickers', () => {
    expect(svc.context()).toBeNull();
    svc.loadContext().subscribe();
    const ctx = { business: { name: 'Shop', mode: 'RETAIL', multiBranch: false, defaultCurrency: 'USD' }, showBranches: false, branches: [] };
    http.expectOne({ method: 'GET', url: `${API}/context` }).flush(ctx);
    expect(svc.context()?.showBranches).toBe(false);
  });

  it('creates a branch', () => {
    const body = { code: 'NORTH', name: 'North', address: null, phone: null, currency: 'HTG', active: true };
    svc.createBranch(body).subscribe();
    expect(http.expectOne({ method: 'POST', url: `${API}` }).request.body).toEqual(body);
  });

  it('saves and deletes exchange rates', () => {
    svc.saveRate({ fromCurrency: 'USD', toCurrency: 'HTG', rate: 131.5, effectiveDate: '2026-11-10' }).subscribe();
    http.expectOne({ method: 'POST', url: `${API}/exchange-rates` }).flush({});
    svc.deleteRate('r1').subscribe();
    http.expectOne({ method: 'DELETE', url: `${API}/exchange-rates/r1` }).flush(null);
  });
});
