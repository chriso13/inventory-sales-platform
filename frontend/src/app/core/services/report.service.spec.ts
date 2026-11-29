import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { environment } from '../../../environments/environment';
import { ReportHeaderRequest } from '../models/models';
import { ReportService } from './report.service';

const API = `${environment.apiUrl}/api/v1/reports`;
const body: ReportHeaderRequest = {
  name: 'Main', companyName: 'Island Market LLC', tagline: null, address: null, contact: null, footerText: null,
  accentColor: '#1f3a5f', isDefault: true,
};

describe('ReportService headers', () => {
  let svc: ReportService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    svc = TestBed.inject(ReportService);
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  it('lists, adds, changes and deletes headers', () => {
    svc.headers().subscribe();
    http.expectOne({ method: 'GET', url: `${API}/headers` }).flush([]);
    svc.addHeader(body).subscribe();
    expect(http.expectOne({ method: 'POST', url: `${API}/headers` }).request.body).toEqual(body);
    svc.updateHeader('h1', body).subscribe();
    http.expectOne({ method: 'PUT', url: `${API}/headers/h1` }).flush({});
    svc.deleteHeader('h1').subscribe();
    http.expectOne({ method: 'DELETE', url: `${API}/headers/h1` }).flush(null);
  });

  it('sends the chosen header when a report is generated', () => {
    svc.generate({ type: 'WEEKLY', language: 'en', headerId: 'h1' }).subscribe();
    const req = http.expectOne(`${API}/generate`);
    expect(req.request.body.headerId).toBe('h1');
    req.flush({});
  });
});
