import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { NavigationEnd, Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { filter } from 'rxjs';
import { AuthService } from '../../core/services/auth.service';
import { I18nService, Lang } from '../../core/services/i18n.service';
import { ThemeService } from '../../core/services/theme.service';
import { BranchService } from '../../core/services/branch.service';
import { UserService } from '../../core/services/user.service';
import { TranslatePipe } from '../../core/pipes/translate.pipe';
import { Icon } from '../../shared/icon/icon';

interface NavItem { path: string; icon: string; label: string; perms: string[]; }

const NAV: NavItem[] = [
  { path: '/dashboard', icon: 'dashboard', label: 'nav.dashboard', perms: [] },
  { path: '/pos', icon: 'cart', label: 'nav.pos', perms: ['SALE_CREATE'] },
  { path: '/sales', icon: 'receipt', label: 'nav.sales', perms: ['SALE_VIEW'] },
  { path: '/products', icon: 'box', label: 'nav.products', perms: ['PRODUCT_VIEW'] },
  { path: '/inventory', icon: 'stock', label: 'nav.inventory', perms: ['INVENTORY_VIEW'] },
  { path: '/purchasing', icon: 'box', label: 'nav.purchasing', perms: ['PO_VIEW'] },
  { path: '/payables', icon: 'cash', label: 'nav.payables', perms: ['AP_VIEW'] },
  { path: '/register', icon: 'cash', label: 'nav.register', perms: ['REGISTER_OPERATE', 'REGISTER_VIEW'] },
  { path: '/customers', icon: 'users', label: 'nav.customers', perms: ['CUSTOMER_VIEW'] },
  { path: '/credit', icon: 'cash', label: 'nav.credit', perms: ['CREDIT_VIEW'] },
  { path: '/reports', icon: 'chart', label: 'nav.reports', perms: ['REPORT_VIEW'] },
  { path: '/notifications', icon: 'mail', label: 'nav.notifications', perms: ['NOTIFICATION_MANAGE'] },
  { path: '/branches', icon: 'shield', label: 'nav.branches', perms: ['BRANCH_VIEW', 'BUSINESS_MANAGE'] },
  { path: '/users', icon: 'user', label: 'nav.users', perms: ['USER_MANAGE'] },
  { path: '/roles', icon: 'shield', label: 'nav.roles', perms: ['ROLE_MANAGE'] },
  { path: '/audit', icon: 'search', label: 'nav.audit', perms: ['AUDIT_VIEW', 'AUDIT_VIEW_FINANCIAL', 'AUDIT_VIEW_SECURITY'] },
];

/** Page frame: fixed sidebar on laptop and up, slide-in drawer on tablet/phone, bottom bar on phone. */
@Component({
  selector: 'app-shell',
  imports: [RouterOutlet, RouterLink, RouterLinkActive, Icon, TranslatePipe],
  templateUrl: './shell.html',
  styleUrl: './shell.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class Shell {
  protected readonly auth = inject(AuthService);
  protected readonly i18n = inject(I18nService);
  protected readonly theme = inject(ThemeService);
  private readonly users = inject(UserService);
  private readonly router = inject(Router);
  private readonly branchApi = inject(BranchService);

  protected readonly drawerOpen = signal(false);
  protected readonly branches = computed(() => this.branchApi.context()?.branches ?? []);
  /** Shown for head office (can switch) and for staff of a multi-branch business (label only). */
  protected readonly showBranch = computed(() => this.branches().length > 1 && (this.auth.headOffice() || (this.branchApi.context()?.showBranches ?? false)));
  protected readonly branchName = computed(() => {
    const id = this.auth.branchId();
    return id ? (this.branches().find((b) => b.id === id)?.name ?? '') : '';
  });
  protected readonly nav = computed(() => {
    this.auth.user();
    return NAV.filter((n) => this.auth.hasAny(...n.perms));
  });
  /** First four allowed items appear in the phone bottom bar. */
  protected readonly bottom = computed(() => {
    const preferred = ['/dashboard', '/pos', '/sales', '/products'];
    const items = this.nav();
    const picked = preferred.map((p) => items.find((i) => i.path === p)).filter((i): i is NavItem => !!i);
    return picked.length >= 3 ? picked : items.slice(0, 4);
  });

  constructor() {
    this.branchApi.loadContext().subscribe({ error: () => undefined });
    this.router.events.pipe(filter((e) => e instanceof NavigationEnd)).subscribe(() => this.drawerOpen.set(false));
  }

  /** Head office: 'ALL' or a branch id. The session is replaced, then the page reloads so every screen shows that branch. */
  protected switchBranch(value: string): void {
    this.auth.switchBranch(value === 'ALL' ? null : value).subscribe({ next: () => location.reload(), error: () => undefined });
  }

  protected toggleLang(): void {
    const next: Lang = this.i18n.lang() === 'en' ? 'fr' : 'en';
    void this.i18n.use(next).then(() => {
      this.auth.setLanguage(next);
      this.users.setMyLanguage(next).subscribe({ error: () => undefined });
    });
  }
}
