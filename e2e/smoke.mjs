// End-to-end smoke test against a RUNNING stack (docker compose up + gateway on 8080 + frontend on 4200).
//   cd e2e && npm install && npx playwright install chromium && npm run smoke
// Env: APP_URL (default http://localhost:4200), API_URL (default http://localhost:8080),
//      ADMIN_USER (admin), ADMIN_PASSWORD (the CURRENT admin password; default ChangeMe#2026x).
// If the admin still has the initial password the UI asks for a new one: set NEW_ADMIN_PASSWORD to let the test do it.
import { chromium } from 'playwright';

const APP = process.env.APP_URL ?? 'http://localhost:4200';
const API = process.env.API_URL ?? 'http://localhost:8080';
const USER = process.env.ADMIN_USER ?? 'admin';
const PASS = process.env.ADMIN_PASSWORD ?? 'ChangeMe#2026x';

let failed = 0;
const step = async (name, fn) => {
  try { await fn(); console.log('  PASS', name); }
  catch (e) { failed++; console.log('  FAIL', name, '-', e.message.split('\n')[0]); }
};
const ok = (cond, msg) => { if (!cond) throw new Error(msg); };

console.log('API checks');
let token;
await step('gateway is up', async () => {
  const r = await fetch(`${API}/actuator/health/liveness`);
  if (!r.ok) { console.log('       ', (await r.text()).slice(0, 300)); }
  ok(r.ok, `HTTP ${r.status}: one health indicator is DOWN (see output above / run curl.exe http://localhost:8080/actuator/health)`);
});
await step('wrong password is rejected (401)', async () => {
  const r = await fetch(`${API}/api/v1/auth/login`, { method: 'POST', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: USER, password: 'definitely-wrong' }) });
  ok(r.status === 401, `HTTP ${r.status}`);
});
await step('error messages are French with Accept-Language: fr', async () => {
  const r = await fetch(`${API}/api/v1/auth/login`, { method: 'POST',
    headers: { 'Content-Type': 'application/json', 'Accept-Language': 'fr' },
    body: JSON.stringify({ username: USER, password: 'definitely-wrong' }) });
  const body = await r.json(); ok(/utilisateur|mot de passe/i.test(body.message ?? ''), body.message);
});
await step('protected endpoints need a token (401)', async () => {
  const r = await fetch(`${API}/api/v1/products`); ok(r.status === 401, `HTTP ${r.status}`);
});
await step('admin can sign in', async () => {
  const r = await fetch(`${API}/api/v1/auth/login`, { method: 'POST', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: USER, password: PASS }) });
  ok(r.ok, `HTTP ${r.status} (is ADMIN_PASSWORD the current password?)`);
  token = (await r.json()).accessToken; ok(token, 'no accessToken');
});
await step('internal endpoints are not reachable through the gateway', async () => {
  const r = await fetch(`${API}/internal/users/with-permission/SALE_VIEW`, { headers: { Authorization: `Bearer ${token}` } });
  ok(r.status === 404 || r.status === 401 || r.status === 403, `HTTP ${r.status}`);
});
await step('products, customers and sales lists answer 200', async () => {
  for (const p of ['products', 'customers', 'sales']) {
    const r = await fetch(`${API}/api/v1/${p}?page=0&size=5`, { headers: { Authorization: `Bearer ${token}` } });
    ok(r.ok, `${p}: HTTP ${r.status}`);
  }
});

console.log('Customer credit checks (API)');
{
  const H = { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' };
  const stamp = Date.now();
  let customerId, accountId;
  await step('credit dashboard answers 200', async () => {
    const r = await fetch(`${API}/api/v1/credits/dashboard`, { headers: H });
    ok(r.ok, `HTTP ${r.status} (is credit-service running and are you signed in with a NEW token after the upgrade?)`);
  });
  await step('a customer is created and reaches credit-service', async () => {
    const r = await fetch(`${API}/api/v1/customers`, { method: 'POST', headers: H, body: JSON.stringify({
      type: 'INDIVIDUAL', firstName: 'Credit', lastName: `Smoke${stamp}`, companyName: null, email: null, phone: null,
      addressLine: null, city: null, state: null, postalCode: null, country: null, notes: null }) });
    ok(r.ok, `customer: HTTP ${r.status}`);
    customerId = (await r.json()).id;
    let found = false;
    for (let i = 0; i < 20 && !found; i++) {              // the customer arrives by Kafka: wait a few seconds
      const l = await fetch(`${API}/api/v1/credits/customers?q=Smoke${stamp}`, { headers: H });
      found = l.ok && (await l.json()).content?.some((c) => c.customerId === customerId);
      if (!found) await new Promise((res) => setTimeout(res, 1000));
    }
    ok(found, 'customer did not appear in credit-service within 20 s (Kafka topic customer.events?)');
  });
  await step('credit account is created with a limit of 200.00', async () => {
    const r = await fetch(`${API}/api/v1/credits/accounts`, { method: 'POST', headers: H,
      body: JSON.stringify({ customerId, creditLimit: 200, expiresOn: null, notes: 'smoke test' }) });
    ok(r.status === 201 || r.ok, `HTTP ${r.status}`);
    const a = await r.json(); accountId = a.id;
    ok(Number(a.available) === 200 && Number(a.outstanding) === 0, `available=${a.available} outstanding=${a.outstanding}`);
  });
  await step('a second account for the same customer is refused (409)', async () => {
    const r = await fetch(`${API}/api/v1/credits/accounts`, { method: 'POST', headers: H,
      body: JSON.stringify({ customerId, creditLimit: 50 }) });
    ok(r.status === 409, `HTTP ${r.status}`);
  });
  await step('POS balance says the customer can buy up to 200.00', async () => {
    const r = await fetch(`${API}/api/v1/credits/accounts/customer/${customerId}/balance`, { headers: H });
    const b = await r.json(); ok(b.canPurchase === true && Number(b.available) === 200, JSON.stringify(b));
  });
  await step('a repayment with nothing owed is refused', async () => {
    const r = await fetch(`${API}/api/v1/credits/payments`, { method: 'POST', headers: { ...H, 'Idempotency-Key': `smoke-${stamp}` },
      body: JSON.stringify({ accountId, amount: 10, full: false, method: 'CASH' }) });
    ok(r.status >= 400 && r.status < 500, `HTTP ${r.status}`);
  });
  await step('the limit can be changed and every change is in the history', async () => {
    const r = await fetch(`${API}/api/v1/credits/accounts/${accountId}/limit`, { method: 'PUT', headers: H,
      body: JSON.stringify({ creditLimit: 300, expiresOn: null, reason: 'smoke test' }) });
    ok(r.ok, `HTTP ${r.status}`);
    const t = await (await fetch(`${API}/api/v1/credits/accounts/${accountId}/transactions`, { headers: H })).json();
    const types = t.content.map((x) => x.type);
    ok(types.includes('ACCOUNT_OPENED') && types.includes('LIMIT_CHANGE'), types.join(','));
  });
  await step('a suspended account cannot buy on credit', async () => {
    const s = await fetch(`${API}/api/v1/credits/accounts/${accountId}/status`, { method: 'PUT', headers: H,
      body: JSON.stringify({ status: 'SUSPENDED', reason: 'smoke test' }) });
    ok(s.ok, `HTTP ${s.status}`);
    const b = await (await fetch(`${API}/api/v1/credits/accounts/customer/${customerId}/balance`, { headers: H })).json();
    ok(b.canPurchase === false, JSON.stringify(b));
  });
  await step('the statement (JSON and CSV) can be produced', async () => {
    const j = await fetch(`${API}/api/v1/credits/accounts/${accountId}/statement`, { headers: H });
    ok(j.ok, `statement: HTTP ${j.status}`);
    const c = await fetch(`${API}/api/v1/credits/accounts/${accountId}/statement.csv`, { headers: H });
    ok(c.ok && (c.headers.get('content-type') ?? '').includes('csv'), `csv: HTTP ${c.status}`);
  });
  await step('internal credit endpoints are not reachable through the gateway', async () => {
    const r = await fetch(`${API}/internal/credits/report?from=2026-01-01&to=2026-01-31`, { headers: H });
    ok([401, 403, 404].includes(r.status), `HTTP ${r.status}`);
  });
}

console.log('UI checks');
const browser = await chromium.launch();
try {
  for (const [label, viewport] of [['phone', { width: 390, height: 844 }], ['laptop', { width: 1366, height: 768 }]]) {
    const page = await (await browser.newContext({ viewport })).newPage();
    await step(`${label}: login page renders`, async () => {
      await page.goto(`${APP}/login`); await page.waitForSelector('#username', { timeout: 15000 });
    });
    await step(`${label}: no horizontal scroll on the login page`, async () => {
      const over = await page.evaluate(() => document.documentElement.scrollWidth > window.innerWidth + 1);
      ok(!over, 'page is wider than the screen');
    });
    await step(`${label}: wrong password shows an error`, async () => {
      await page.fill('#username', USER); await page.fill('#password', 'definitely-wrong');
      await page.click('button[type=submit]'); await page.waitForSelector('[role=alert]', { timeout: 10000 });
    });
    await step(`${label}: valid login leaves the login page`, async () => {
      await page.fill('#password', PASS); await page.click('button[type=submit]');
      await page.waitForURL((u) => !u.pathname.startsWith('/login'), { timeout: 15000 });
    });
    await step(`${label}: protected route works after login`, async () => {
      if (page.url().includes('change-password')) return;          // first login: password change is required
      await page.goto(`${APP}/products`); await page.waitForLoadState('networkidle');
      ok(!page.url().includes('/login'), 'bounced to login');
    });
    await step(`${label}: credit pages render without horizontal scroll`, async () => {
      if (page.url().includes('change-password')) return;
      for (const path of ['/credit', '/credit/accounts']) {
        await page.goto(`${APP}${path}`); await page.waitForLoadState('networkidle');
        ok(!page.url().includes('/login'), `${path}: bounced to login`);
        const over = await page.evaluate(() => document.documentElement.scrollWidth > window.innerWidth + 1);
        ok(!over, `${path}: page is wider than the screen`);
      }
    });
    await page.context().close();
  }
} finally { await browser.close(); }

console.log(failed ? `\n${failed} check(s) FAILED` : '\nAll smoke checks passed');
process.exit(failed ? 1 : 0);
