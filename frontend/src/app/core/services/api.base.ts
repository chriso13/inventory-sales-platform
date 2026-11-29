import { HttpClient } from '@angular/common/http';
import { inject } from '@angular/core';
import { environment } from '../../../environments/environment';

/** Shared bits for the API services. */
export abstract class ApiBase {
  protected readonly http = inject(HttpClient);
  protected url(path: string): string { return `${environment.apiUrl}/api/v1${path}`; }
}
