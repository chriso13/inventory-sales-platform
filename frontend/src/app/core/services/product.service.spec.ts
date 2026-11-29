import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { environment } from '../../../environments/environment';
import { ProductService } from './product.service';

const API = `${environment.apiUrl}/api/v1/products`;

describe('ProductService branch assignment', () => {
  let svc: ProductService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    svc = TestBed.inject(ProductService);
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  it('sets a branch price with PUT', () => {
    svc.assign('p1', 'b1', 12.5).subscribe();
    const req = http.expectOne({ method: 'PUT', url: `${API}/p1/branches/b1` });
    expect(req.request.body).toEqual({ priceOverride: 12.5 });
    req.flush({ productId: 'p1', branchId: 'b1', priceOverride: 12.5, active: true });
  });

  it('uses the business price when no branch price is given', () => {
    svc.assign('p1', 'b1', null).subscribe();
    const req = http.expectOne({ method: 'PUT', url: `${API}/p1/branches/b1` });
    expect(req.request.body).toEqual({ priceOverride: null });
    req.flush({});
  });

  it('removes a product from a branch', () => {
    svc.unassign('p1', 'b1').subscribe();
    http.expectOne({ method: 'DELETE', url: `${API}/p1/branches/b1` }).flush(null);
  });
});
