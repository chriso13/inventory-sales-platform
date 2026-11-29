import { HttpParams } from '@angular/common/http';
import { Paged, PageResponse } from '../models/models';

/** Builds query params and skips empty values. */
export function params(values: Record<string, string | number | boolean | null | undefined>): HttpParams {
  let p = new HttpParams();
  for (const [k, v] of Object.entries(values)) {
    if (v !== null && v !== undefined && v !== '') { p = p.set(k, String(v)); }
  }
  return p;
}

/** Same result for both Spring page formats. */
export function toPaged<T>(r: PageResponse<T>): Paged<T> {
  const total = r.page?.totalElements ?? r.totalElements ?? r.content.length;
  const size = r.page?.size ?? r.size ?? r.content.length;
  const pages = r.page?.totalPages ?? r.totalPages ?? 1;
  const page = r.page?.number ?? r.number ?? 0;
  return { items: r.content, total, page, size, pages };
}
