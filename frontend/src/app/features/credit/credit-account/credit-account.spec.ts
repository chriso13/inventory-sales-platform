import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { AuthService } from '../../../core/services/auth.service';
import { CreditService } from '../../../core/services/credit.service';
import { CreditAccount } from '../../../core/models/models';
import { i18nStub } from '../../../../testing/stubs';
import { CreditAccountPage } from './credit-account';

const account = (over: Partial<CreditAccount> = {}): CreditAccount => ({
  id: 'a1', accountNumber: 'CR-000001', customerId: 'c1', customerName: 'Ana', creditLimit: 300, outstanding: 300, available: 0,
  totalCreditUsed: 300, totalRepaid: 0, utilizationPercent: 100, status: 'ACTIVE', approvedAt: '2026-01-01T00:00:00Z',
  expiresOn: null, expired: false, approvedBy: 'admin', notes: null, createdAt: '2026-01-01T00:00:00Z', ...over,
});

describe('CreditAccountPage', () => {
  let api: Record<string, ReturnType<typeof vi.fn>>;

  function make(perms: string[] = ['CREDIT_VIEW', 'CREDIT_PAYMENT', 'CREDIT_MANAGE']) {
    TestBed.configureTestingModule({
      providers: [
        i18nStub,
        provideRouter([]),
        { provide: CreditService, useValue: api },
        { provide: AuthService, useValue: { has: (p: string) => perms.includes(p) } },
        { provide: ActivatedRoute, useValue: { snapshot: { paramMap: { get: () => 'a1' } } } },
      ],
    });
    const f = TestBed.createComponent(CreditAccountPage);
    f.detectChanges();
    return { f, c: f.componentInstance as unknown as Record<string, any> };
  }

  beforeEach(() => {
    api = {
      account: vi.fn().mockReturnValue(of(account())),
      purchases: vi.fn().mockReturnValue(of([])),
      payments: vi.fn().mockReturnValue(of({ items: [], total: 0, page: 0, size: 25, pages: 1 })),
      transactions: vi.fn().mockReturnValue(of({ items: [], total: 0, page: 0, size: 25, pages: 1 })),
      statement: vi.fn(),
      pay: vi.fn().mockReturnValue(of({ status: 'SUCCEEDED', remainingAfter: 160 })),
    };
  });

  it('loads the account and offers repayment while something is owed', () => {
    const { c } = make();
    expect(api['account']).toHaveBeenCalledWith('a1');
    expect(c['canRepay']()).toBe(true);
  });

  it('hides repayment when nothing is owed or the user may not record payments', () => {
    api['account'].mockReturnValue(of(account({ outstanding: 0, available: 300 })));
    expect(make().c['canRepay']()).toBe(false);
    TestBed.resetTestingModule();
    api['account'].mockReturnValue(of(account()));
    expect(make(['CREDIT_VIEW']).c['canRepay']()).toBe(false);
  });

  it('pays the whole balance without sending an amount', () => {
    const { c } = make();
    c['repay']();
    const [req, key] = api['pay'].mock.calls[0];
    expect(req).toMatchObject({ accountId: 'a1', full: true, amount: null, method: 'CASH' });
    expect(typeof key).toBe('string');
    expect(c['lastRemaining']()).toBe(160);
  });

  it('refuses an installment above the balance owed and sends a valid one', () => {
    const { c } = make();
    c['setMode']('partial');
    c['payForm'].controls.amount.setValue(500);
    c['repay']();
    expect(api['pay']).not.toHaveBeenCalled();
    expect(c['error']()).toContain('credit.pay.amountRange');
    c['payForm'].controls.amount.setValue(140);
    c['repay']();
    expect(api['pay'].mock.calls[0][0]).toMatchObject({ full: false, amount: 140 });
  });
});
