import path from 'node:path';
import { expect, test, type APIRequestContext, type Browser, type Page } from '@playwright/test';

/**
 * The README's screenshots, in English (docs/images) and in Turkish (docs/images/tr), taken from the running stack.
 * Four orders are placed and approved on the way, so take them on demo data that can be spared.
 */

const IMAGES = path.join(__dirname, '..', '..', 'docs', 'images');
const LANGUAGES = [['en', IMAGES], ['tr', path.join(IMAGES, 'tr')]] as const;
const DESKTOP = { width: 1440, height: 900 };
const PHONE = { width: 390, height: 844 };

/** The demo button of each role carries the person's name in either language. */
const PERSON = { trader: 'Deniz Yılmaz', approver: 'Elif Demir', admin: 'Umut Aydın' };
type Role = keyof typeof PERSON;

const DECISION = {
  en: { approve: 'Approve', confirm: 'Confirm approval', waiting: 'Waiting for the other approvers.' },
  tr: { approve: 'Onayla', confirm: 'Onayı tamamla', waiting: 'Diğer onaycıların kararı bekleniyor.' }
};

test('README screenshots', async ({ browser, baseURL, request }) => {
  test.setTimeout(180_000);
  const thyao = await place(request, 'trader', { symbol: 'THYAO', side: 'BUY', quantity: 1000, price: 60 });
  const sise = await place(request, 'trader', { symbol: 'SISE', side: 'BUY', quantity: 40, price: 101.25 });
  const garan = await place(request, 'trader2', { symbol: 'GARAN', side: 'SELL', quantity: 300, price: 130 });

  for (const [lang, folder] of LANGUAGES) {
    const shot = (page: Page, name: string) => save(page, path.join(folder, name));
    await shot(await open(browser, baseURL!, 'trader', lang, '/orders'), 'trader-dashboard.png');
    await shot(await open(browser, baseURL!, 'approver', lang, '/approvals'), 'approver-inbox.png');
    await shot(await open(browser, baseURL!, 'admin', lang, '/admin'), 'admin-pending.png');
    const phone = await open(browser, baseURL!, 'approver', lang, '/approvals', PHONE);
    await phone.locator('tbody tr').filter({ hasText: 'THYAO' }).first().click();
    await expect(phone.getByText('THYAO').first()).toBeVisible();
    // the first screen only: below it the phone page is empty
    await save(phone, path.join(folder, 'approver-phone.png'), false);
  }

  // A level 3 order needs two approvals. In each language the approver approves one in the web app, and the receipt
  // shows it waiting for the second.
  const asels = await place(request, 'trader', { symbol: 'ASELS', side: 'BUY', quantity: 500, price: 120 });
  for (const [[lang, folder], symbol] of [[LANGUAGES[0], 'THYAO'], [LANGUAGES[1], 'ASELS']] as const) {
    const desk = await open(browser, baseURL!, 'approver', lang, '/approvals');
    await desk.getByRole('button', { name: new RegExp(`^${symbol}`) }).first().click();
    const panel = desk.locator('g-decision-panel');
    await panel.getByRole('button', { name: DECISION[lang].approve, exact: true }).click();
    await panel.getByRole('button', { name: DECISION[lang].confirm }).click();
    await expect(panel.getByText(DECISION[lang].waiting)).toBeVisible();
    await save(desk, path.join(folder, 'approval-detail.png'));
  }

  await decide(request, 'approver4', thyao);
  await decide(request, 'approver4', asels);
  await decide(request, 'approver5', sise);
  await decide(request, 'approver5', garan);
  for (const order of [thyao, asels, sise, garan]) {
    await expect.poll(() => status(request, order), { timeout: 20_000 }).toBe('EXECUTED');
  }
  for (const [lang, folder] of LANGUAGES) {
    const trail = await open(browser, baseURL!, 'admin', lang, '/admin/audit');
    await expect(trail.getByText(lang === 'en' ? 'Verified' : 'Doğrulandı')).toBeVisible();
    await save(trail, path.join(folder, 'audit-trail.png'));
  }
});

/** Logs in as the role with its demo button, in the given language, and opens the page once its data is on screen. */
async function open(browser: Browser, baseURL: string, role: Role, lang: string, page: string, viewport = DESKTOP): Promise<Page> {
  const context = await browser.newContext({ baseURL, viewport, deviceScaleFactor: viewport === PHONE ? 2 : 1 });
  await context.addInitScript(language => localStorage.setItem('mlas.lang', language), lang);
  const tab = await context.newPage();
  await tab.goto('/login');
  await tab.getByRole('button', { name: new RegExp(PERSON[role]) }).click();
  await tab.waitForURL(url => !url.pathname.endsWith('/login'));
  await tab.goto(page);
  await expect(tab.locator('tbody tr, .rows li, .empty').first()).toBeVisible();
  return tab;
}

async function save(page: Page, file: string, fullPage = true): Promise<void> {
  // fonts and the live stream's first reload settle within a moment
  await page.waitForTimeout(1_000);
  await page.screenshot({ path: file, fullPage, animations: 'disabled' });
  await page.context().close();
}

type Order = { id: string; trader: string };

async function place(api: APIRequestContext, trader: string, order: object): Promise<Order> {
  const response = await api.post('/api/orders', { headers: await bearer(api, trader), data: order });
  expect(response.status()).toBe(201);
  return { id: (await response.json()).id, trader };
}

async function decide(api: APIRequestContext, approver: string, order: Order): Promise<void> {
  const headers = await bearer(api, approver);
  const pending: { id: string; subject: { id: string } }[] = await (await api.get('/api/approvals/pending', { headers })).json();
  const request = pending.find(candidate => candidate.subject.id === order.id)!;
  expect((await api.post(`/api/approvals/${request.id}/approve`, { headers, data: {} })).ok()).toBe(true);
}

async function status(api: APIRequestContext, order: Order): Promise<string> {
  return (await (await api.get(`/api/orders/${order.id}`, { headers: await bearer(api, order.trader) })).json()).status;
}

async function bearer(api: APIRequestContext, username: string): Promise<Record<string, string>> {
  const login = await api.post('/api/auth/login', { data: { username, password: 'demo' } });
  return { Authorization: `Bearer ${(await login.json()).accessToken}` };
}
