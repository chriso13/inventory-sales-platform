import { Injectable } from '@angular/core';
import { Observable, map } from 'rxjs';
import { NotificationDto, Paged, PageResponse } from '../models/models';
import { ApiBase } from './api.base';
import { params, toPaged } from './api.util';

@Injectable({ providedIn: 'root' })
export class NotificationService extends ApiBase {
  list(f: { status?: string; type?: string; page?: number; size?: number }): Observable<Paged<NotificationDto>> {
    return this.http.get<PageResponse<NotificationDto>>(this.url('/notifications'), { params: params(f) }).pipe(map(toPaged));
  }
  summary(): Observable<Record<string, number>> { return this.http.get<Record<string, number>>(this.url('/notifications/summary')); }
  get(id: string): Observable<NotificationDto> { return this.http.get<NotificationDto>(this.url(`/notifications/${id}`)); }
  retry(id: string): Observable<NotificationDto> { return this.http.post<NotificationDto>(this.url(`/notifications/${id}/retry`), {}); }
  sendTest(email: string, language: string): Observable<NotificationDto> {
    return this.http.post<NotificationDto>(this.url('/notifications/test'), { email, language });
  }
}
