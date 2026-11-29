import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router } from '@angular/router';
import { AuthService } from '../../core/services/auth.service';
import { I18nService } from '../../core/services/i18n.service';
import { ThemeService } from '../../core/services/theme.service';
import { errorText } from '../../core/services/error.util';
import { TranslatePipe } from '../../core/pipes/translate.pipe';
import { Icon } from '../../shared/icon/icon';

@Component({
  selector: 'app-login',
  imports: [ReactiveFormsModule, TranslatePipe, Icon],
  templateUrl: './login.html',
  styleUrl: './login.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class Login {
  private readonly fb = inject(FormBuilder);
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  protected readonly i18n = inject(I18nService);
  protected readonly theme = inject(ThemeService);

  protected readonly busy = signal(false);
  protected readonly error = signal('');
  protected readonly show = signal(false);
  protected readonly form = this.fb.nonNullable.group({
    username: ['', Validators.required],
    password: ['', Validators.required],
  });

  protected submit(): void {
    if (this.form.invalid || this.busy()) { this.form.markAllAsTouched(); return; }
    this.busy.set(true);
    this.error.set('');
    const { username, password } = this.form.getRawValue();
    this.auth.login(username.trim(), password).subscribe({
      next: (r) => {
        this.busy.set(false);
        void this.i18n.use(r.user.language === 'fr' ? 'fr' : 'en');
        void this.router.navigateByUrl(r.mustChangePassword ? '/change-password' : '/dashboard');
      },
      error: (e: unknown) => { this.busy.set(false); this.error.set(errorText(e, this.i18n)); },
    });
  }

  protected toggleLang(): void { void this.i18n.use(this.i18n.lang() === 'en' ? 'fr' : 'en'); }
}
