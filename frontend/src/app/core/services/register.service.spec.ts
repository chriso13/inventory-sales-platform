import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { environment } from '../../../environments/environment';
import { RegisterService } from './register.service';

const API = `${environment.apiUrl}/api/v1/registers`;

describe('RegisterService', () => {
  let svc: RegisterService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    svc = TestBed.inject(RegisterService);
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  it('opens a shift with the float', () => {
    svc.open('r1', 150).subscribe();
    const req = http.expectOne({ method: 'POST', url: `${API}/shifts` });
    expect(req.request.body).toEqual({ registerId: 'r1', openingFloat: 150 });
    req.flush({});
  });

  it('records a paid-out and closes with the counted cash', () => {
    svc.movement('s1', 'PAID_OUT', 20, 'bank drop').subscribe();
    expect(http.expectOne({ method: 'POST', url: `${API}/shifts/s1/movements` }).request.body)
      .toEqual({ type: 'PAID_OUT', amount: 20, reason: 'bank drop' });
    svc.close('s1', 295.5, null).subscribe();
    expect(http.expectOne({ method: 'POST', url: `${API}/shifts/s1/close` }).request.body)
      .toEqual({ countedCash: 295.5, notes: null });
  });

  it('gets no current shift when the server answers 204', () => {
    let got: unknown = 'unset';
    svc.current().subscribe((s) => (got = s));
    http.expectOne({ method: 'GET', url: `${API}/shifts/current` }).flush(null, { status: 204, statusText: 'No Content' });
    expect(got).toBeNull();
  });

  it('lists shifts needing review', () => {
    svc.shifts({ needsReview: true }).subscribe();
    http.expectOne((r) => r.url === `${API}/shifts` && r.params.get('needsReview') === 'true')
      .flush({ content: [], totalElements: 0, totalPages: 0, number: 0, size: 20 });
  });
});
