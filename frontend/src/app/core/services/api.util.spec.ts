import { params, toPaged } from './api.util';

describe('params', () => {
  it('skips empty values and keeps the rest', () => {
    const p = params({ q: 'abc', status: '', page: 0, flag: false, none: null, undef: undefined });
    expect(p.keys().sort()).toEqual(['flag', 'page', 'q']);
    expect(p.get('page')).toBe('0');
    expect(p.get('flag')).toBe('false');
  });
});

describe('toPaged', () => {
  it('reads the counters from the "page" object', () => {
    const r = toPaged({ content: [1, 2], page: { size: 2, number: 1, totalElements: 7, totalPages: 4 } });
    expect(r).toEqual({ items: [1, 2], total: 7, page: 1, size: 2, pages: 4 });
  });
  it('reads the counters from the top level (classic Spring page)', () => {
    const r = toPaged({ content: [1], totalElements: 1, totalPages: 1, number: 0, size: 20 });
    expect(r.total).toBe(1);
    expect(r.size).toBe(20);
  });
  it('copes with a bare list', () => {
    const r = toPaged({ content: ['a', 'b', 'c'] });
    expect(r.total).toBe(3);
    expect(r.pages).toBe(1);
  });
});
