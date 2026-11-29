import { errorText } from './error.util';
import { I18nService } from './i18n.service';

const i18n = { t: (k: string) => k } as unknown as I18nService;

describe('errorText', () => {
  it('uses the server message', () => {
    expect(errorText({ status: 409, code: 'X', message: 'Already exists' }, i18n)).toBe('Already exists');
  });
  it('adds field details', () => {
    const t = errorText({ status: 400, code: 'V', message: 'Invalid', details: { sku: 'bad', name: 'blank' } }, i18n);
    expect(t).toBe('Invalid (sku: bad; name: blank)');
  });
  it('explains network failures', () => {
    expect(errorText({ status: 0, code: 'NETWORK', message: '' }, i18n)).toBe('error.network');
  });
  it('falls back for unknown values', () => {
    expect(errorText(null, i18n)).toBe('error.unknown');
    expect(errorText({ status: 500, code: 'E', message: '' }, i18n)).toBe('error.unknown');
  });
});
