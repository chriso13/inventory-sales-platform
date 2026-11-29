import { TestBed } from '@angular/core/testing';
import { Pagination } from './pagination/pagination';
import { StatusBadge } from './status-badge/status-badge';
import { ConfirmDialog } from './confirm-dialog/confirm-dialog';
import { ToastService } from '../core/services/toast.service';
import { i18nStub } from '../../testing/stubs';

describe('shared components', () => {
  beforeEach(() => TestBed.configureTestingModule({ providers: [i18nStub] }));

  it('pagination: shows range and emits the neighbouring page', () => {
    const f = TestBed.createComponent(Pagination);
    f.componentRef.setInput('data', { items: [], total: 45, page: 1, size: 20, pages: 3 });
    f.detectChanges();
    const el: HTMLElement = f.nativeElement;
    expect(el.textContent).toContain('"from":21');
    expect(el.textContent).toContain('"to":40');
    const emitted: number[] = [];
    f.componentInstance.pageChange.subscribe((p) => emitted.push(p));
    const buttons = el.querySelectorAll('button');
    buttons[0].click();
    buttons[1].click();
    expect(emitted).toEqual([0, 2]);
  });

  it('pagination: disables Previous on the first page and Next on the last', () => {
    const f = TestBed.createComponent(Pagination);
    f.componentRef.setInput('data', { items: [], total: 5, page: 0, size: 20, pages: 1 });
    f.detectChanges();
    const b = (f.nativeElement as HTMLElement).querySelectorAll('button');
    expect(b[0].disabled).toBe(true);
    expect(b[1].disabled).toBe(true);
  });

  it('pagination: renders nothing when there is no data', () => {
    const f = TestBed.createComponent(Pagination);
    f.componentRef.setInput('data', { items: [], total: 0, page: 0, size: 20, pages: 0 });
    f.detectChanges();
    expect((f.nativeElement as HTMLElement).querySelector('.pager')).toBeNull();
  });

  it.each([
    ['COMPLETED', 'badge-success'],
    ['AWAITING_PAYMENT', 'badge-warning'],
    ['BOUNCED', 'badge-danger'],
    ['SOMETHING_NEW', 'badge-info'],
  ])('status badge: %s gets %s', (status, cls) => {
    const f = TestBed.createComponent(StatusBadge);
    f.componentRef.setInput('status', status);
    f.detectChanges();
    const span = (f.nativeElement as HTMLElement).querySelector('.badge');
    expect(span?.classList.contains(cls)).toBe(true);
    expect(span?.textContent).toContain(`status.${status}`);
  });

  it('confirm dialog: emits confirmed / cancelled', () => {
    const f = TestBed.createComponent(ConfirmDialog);
    f.componentRef.setInput('title', 'T');
    f.componentRef.setInput('message', 'Sure?');
    f.detectChanges();
    const log: string[] = [];
    f.componentInstance.confirmed.subscribe(() => log.push('ok'));
    f.componentInstance.cancelled.subscribe(() => log.push('no'));
    const buttons = (f.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('.foot button');
    buttons[0].click();
    buttons[1].click();
    expect(log).toEqual(['no', 'ok']);
  });

  it('toast service: adds, limits and dismisses', () => {
    vi.useFakeTimers();
    const t = TestBed.inject(ToastService);
    for (let i = 0; i < 6; i++) { t.info(`m${i}`); }
    expect(t.toasts().length).toBe(4);
    const first = t.toasts()[0];
    t.dismiss(first.id);
    expect(t.toasts().length).toBe(3);
    vi.advanceTimersByTime(8000);
    expect(t.toasts().length).toBe(0);
    vi.useRealTimers();
  });
});
