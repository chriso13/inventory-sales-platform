import { ApiError } from '../models/models';
import { I18nService } from './i18n.service';

/** Text to show the user for a failed call. */
export function errorText(err: unknown, i18n: I18nService): string {
  const e = err as Partial<ApiError> | null;
  if (!e || typeof e !== 'object') { return i18n.t('error.unknown'); }
  if (e.code === 'NETWORK') { return i18n.t('error.network'); }
  const details = e.details ? Object.entries(e.details).map(([f, m]) => `${f}: ${m}`).join('; ') : '';
  const base = e.message || i18n.t('error.unknown');
  return details ? `${base} (${details})` : base;
}
