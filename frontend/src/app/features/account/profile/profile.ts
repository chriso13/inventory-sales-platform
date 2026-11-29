import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { AuthService } from '../../../core/services/auth.service';
import { I18nService } from '../../../core/services/i18n.service';
import { UserService } from '../../../core/services/user.service';
import { UserDto } from '../../../core/models/models';
import { TranslatePipe } from '../../../core/pipes/translate.pipe';
import { DateTimePipe } from '../../../core/pipes/format.pipes';
import { PageHeader } from '../../../shared/page-header/page-header';
import { ChangePassword } from '../change-password/change-password';

@Component({
  selector: 'app-profile',
  imports: [TranslatePipe, DateTimePipe, PageHeader, ChangePassword],
  templateUrl: './profile.html',
  styleUrl: './profile.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class Profile {
  protected readonly auth = inject(AuthService);
  protected readonly i18n = inject(I18nService);
  private readonly users = inject(UserService);

  protected readonly me = signal<UserDto | null>(null);
  protected readonly showPassword = signal(false);

  constructor() { this.users.me().subscribe((u) => this.me.set(u)); }
}
