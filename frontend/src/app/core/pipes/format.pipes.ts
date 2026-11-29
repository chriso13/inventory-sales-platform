import { Pipe, PipeTransform, inject } from '@angular/core';
import { environment } from '../../../environments/environment';
import { I18nService } from '../services/i18n.service';

@Pipe({ name: 'money', pure: false })
export class MoneyPipe implements PipeTransform {
  private readonly i18n = inject(I18nService);
  transform(value: number | null | undefined): string {
    if (value === null || value === undefined) { return '—'; }
    return new Intl.NumberFormat(this.i18n.lang(), { style: 'currency', currency: environment.currency }).format(value);
  }
}

@Pipe({ name: 'dt', pure: false })
export class DateTimePipe implements PipeTransform {
  private readonly i18n = inject(I18nService);
  transform(value: string | null | undefined, mode: 'date' | 'datetime' = 'datetime'): string {
    if (!value) { return '—'; }
    const opts: Intl.DateTimeFormatOptions = mode === 'date'
      ? { dateStyle: 'medium' }
      : { dateStyle: 'medium', timeStyle: 'short' };
    return new Intl.DateTimeFormat(this.i18n.lang(), opts).format(new Date(value));
  }
}

@Pipe({ name: 'num', pure: false })
export class NumberPipe implements PipeTransform {
  private readonly i18n = inject(I18nService);
  transform(value: number | null | undefined): string {
    if (value === null || value === undefined) { return '—'; }
    return new Intl.NumberFormat(this.i18n.lang()).format(value);
  }
}
