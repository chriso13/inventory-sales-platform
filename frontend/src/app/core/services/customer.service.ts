import { Injectable } from '@angular/core';
import { Observable, map } from 'rxjs';
import { CustomerDto, CustomerRequest, Paged, PageResponse } from '../models/models';
import { ApiBase } from './api.base';
import { params, toPaged } from './api.util';

@Injectable({ providedIn: 'root' })
export class CustomerService extends ApiBase {
  search(f: { q?: string; active?: boolean; page?: number; size?: number }): Observable<Paged<CustomerDto>> {
    return this.http.get<PageResponse<CustomerDto>>(this.url('/customers'), { params: params(f) }).pipe(map(toPaged));
  }
  get(id: string): Observable<CustomerDto> { return this.http.get<CustomerDto>(this.url(`/customers/${id}`)); }
  create(r: CustomerRequest): Observable<CustomerDto> { return this.http.post<CustomerDto>(this.url('/customers'), r); }
  update(id: string, r: CustomerRequest): Observable<CustomerDto> { return this.http.put<CustomerDto>(this.url(`/customers/${id}`), r); }
  setActive(id: string, active: boolean): Observable<CustomerDto> {
    return this.http.patch<CustomerDto>(this.url(`/customers/${id}/active`), { active });
  }
}
