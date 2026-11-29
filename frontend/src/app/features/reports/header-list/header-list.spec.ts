import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { ReportService } from '../../../core/services/report.service';
import { ToastService } from '../../../core/services/toast.service';
import { ReportHeaderDto } from '../../../core/models/models';
import { i18nStub } from '../../../../testing/stubs';
import { HeaderList, textOn } from './header-list';

const header = (over: Partial<ReportHeaderDto> = {}): ReportHeaderDto => ({
  id: 'h1', name: 'Main', companyName: 'Island Market LLC', tagline: null, address: null, contact: null, footerText: null,
  accentColor: '#2E7D32', isDefault: true, updatedAt: '2026-11-10T12:00:00Z', ...over,
});

describe('HeaderList', () => {
  let api: Record<string, ReturnType<typeof vi.fn>>;
  let toast: { success: ReturnType<typeof vi.fn>; error: ReturnType<typeof vi.fn> };

  function make() {
    const f = TestBed.createComponent(HeaderList);
    f.detectChanges();
    return { f, c: f.componentInstance as unknown as Record<string, any> };
  }

  beforeEach(() => {
    api = {
      headers: vi.fn().mockReturnValue(of([header()])),
      addHeader: vi.fn().mockReturnValue(of(header({ id: 'h2' }))),
      updateHeader: vi.fn().mockReturnValue(of(header())),
      deleteHeader: vi.fn().mockReturnValue(of(undefined)),
    };
    toast = { success: vi.fn(), error: vi.fn() };
    TestBed.configureTestingModule({
      providers: [i18nStub, provideRouter([]), { provide: ReportService, useValue: api }, { provide: ToastService, useValue: toast }],
    });
  });

  it('loads and shows the headers', () => {
    const { f, c } = make();
    expect(api['headers']).toHaveBeenCalled();
    expect(c['items']().length).toBe(1);
    expect(f.nativeElement.textContent).toContain('Island Market LLC');
  });

  it('does not save an incomplete form', () => {
    const { c } = make();
    c['open']('new');
    c['save']();
    expect(api['addHeader']).not.toHaveBeenCalled();
    expect(c['form'].controls.name.touched).toBe(true);
  });

  it('adds a header and reloads the list', () => {
    const { c } = make();
    c['open']('new');
    c['form'].patchValue({ name: '  Second  ', companyName: 'Island Market LLC', accentColor: '#ff0000' });
    c['save']();
    expect(api['addHeader']).toHaveBeenCalledWith(expect.objectContaining({ name: 'Second', companyName: 'Island Market LLC', accentColor: '#ff0000', isDefault: false }));
    expect(toast.success).toHaveBeenCalled();
    expect(api['headers']).toHaveBeenCalledTimes(2);
    expect(c['editing']()).toBeNull();
  });

  it('the first header is proposed as the default', () => {
    api['headers'].mockReturnValue(of([]));
    const { c } = make();
    c['open']('new');
    expect(c['form'].controls.isDefault.value).toBe(true);
  });

  it('edits an existing header with the update call', () => {
    const { c } = make();
    c['open'](header({ tagline: 'Fresh every day' }));
    expect(c['form'].controls.tagline.value).toBe('Fresh every day');
    expect(c['form'].controls.accentColor.value).toBe('#2e7d32');
    c['form'].patchValue({ companyName: 'New name' });
    c['save']();
    expect(api['updateHeader']).toHaveBeenCalledWith('h1', expect.objectContaining({ companyName: 'New name' }));
  });

  it('shows the server error inside the dialog', () => {
    api['addHeader'].mockReturnValue(throwError(() => ({ status: 409, code: 'error.header_name_taken', message: 'A report header with this name already exists.' })));
    const { c } = make();
    c['open']('new');
    c['form'].patchValue({ name: 'Main', companyName: 'X' });
    c['save']();
    expect(c['error']()).toContain('already exists');
    expect(c['busy']()).toBe(false);
    expect(c['editing']()).toBe('new');
  });

  it('deletes after confirmation', () => {
    const { c } = make();
    c['toDelete'].set(header());
    c['remove']();
    expect(api['deleteHeader']).toHaveBeenCalledWith('h1');
    expect(c['toDelete']()).toBeNull();
    expect(toast.success).toHaveBeenCalled();
  });

  it('the preview follows the form', () => {
    const { c } = make();
    c['open']('new');
    c['form'].patchValue({ companyName: 'Live Name', accentColor: '#112233' });
    expect(c['draft']().companyName).toBe('Live Name');
    expect(c['draft']().accentColor).toBe('#112233');
  });
});

describe('textOn', () => {
  it('uses white text on dark colours and dark text on light colours', () => {
    expect(textOn('#1f3a5f')).toBe('#ffffff');
    expect(textOn('#ffe082')).toBe('#111827');
    expect(textOn('not-a-color')).toBe('#ffffff');
  });
});
