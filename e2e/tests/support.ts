import { randomUUID } from 'node:crypto';

import { test as base, expect, type APIRequestContext, type Browser, type Locator, type Page } from '@playwright/test';

export { expect };

export type Role = 'trader' | 'requester' | 'approver' | 'admin';

/** Every page of the application after login, with the role that sees it. */
export const DESKS: [Role, string][] = [
  ['trader', '/orders'],
  ['requester', '/my-requests'],
  ['approver', '/approvals'],
  ['approver', '/decisions'],
  ['admin', '/admin'],
  ['admin', '/admin/policies'],
  ['admin', '/admin/audit']
];

/** Opens one of {@link DESKS} and waits until its data is on screen. */
export async function openDesk(page: Page, role: Role, path: string): Promise<void> {
  await logIn(page, role);
  await page.goto(path);
  await expect(page.locator('tbody tr, .rows li, .empty').first()).toBeVisible();
}

const DEMO: Record<Role, { button: RegExp; home: RegExp }> = {
  trader: { button: /^Trader/, home: /\/orders$/ },
  requester: { button: /^Requester/, home: /\/my-requests$/ },
  approver: { button: /^Approver/, home: /\/approvals$/ },
  admin: { button: /^Admin/, home: /\/admin$/ }
};

/** Logs in with the role's demo button, the way a reviewer would. */
export async function logIn(page: Page, role: Role): Promise<void> {
  await page.goto('/login');
  await page.getByRole('button', { name: DEMO[role].button }).click();
  await expect(page).toHaveURL(DEMO[role].home);
}

async function loggedIn(browser: Browser, baseURL: string | undefined, role: Role, use: (page: Page) => Promise<void>) {
  const context = await browser.newContext({ baseURL });
  const page = await context.newPage();
  await logIn(page, role);
  await use(page);
  await context.close();
}

/** Each role logged in at a browser of its own, so a test can watch one person's screen while another acts. */
export const test = base.extend<Record<Role, Page>>({
  trader: ({ browser, baseURL }, use) => loggedIn(browser, baseURL, 'trader', use),
  requester: ({ browser, baseURL }, use) => loggedIn(browser, baseURL, 'requester', use),
  approver: ({ browser, baseURL }, use) => loggedIn(browser, baseURL, 'approver', use),
  admin: ({ browser, baseURL }, use) => loggedIn(browser, baseURL, 'admin', use)
});

/**
 * A quantity between {@code min} and {@code max}. Picked at random so that each order's amount, which is how the
 * screens show an order, finds that order's row and not one left by an earlier run.
 */
export function quantity(min: number, max: number): number {
  return min + Math.floor(Math.random() * (max - min + 1));
}

const lira = new Intl.NumberFormat('en-GB', { style: 'currency', currency: 'TRY', currencyDisplay: 'narrowSymbol' });

/** Fills in the new-order form, sends a buy order and returns its amount as the screens print it. */
export async function placeOrder(page: Page, order: { symbol: string; quantity: number; price: number }): Promise<string> {
  const form = page.getByRole('region', { name: 'New order' });
  await form.getByLabel('Symbol').fill(order.symbol);
  await typeNumber(form.getByLabel('Quantity'), order.quantity);
  await typeNumber(form.getByLabel(/^Price/), order.price);
  const amount = lira.format(Math.round(order.quantity * order.price * 100) / 100);
  await expect(form.locator('g-amount-block .amt')).toHaveText(amount);
  await form.getByRole('button', { name: 'Send order' }).click();
  await expect(form.getByText(/^Your order has been received/)).toBeVisible();
  return amount;
}

/**
 * A level-1 order of the demo trader, sent through the API, for a test that needs a request waiting for a decision.
 * The test cancels it when done.
 */
export async function pendingOrder(api: APIRequestContext) {
  const trader = await bearer(api, 'trader');
  const response = await api.post('/api/orders', { headers: trader, data: { symbol: 'SISE', side: 'BUY', quantity: quantity(10, 98), price: 101.25 } });
  expect(response.status()).toBe(201);
  const order: { id: string; amount: number } = await response.json();
  const pending: { id: string; subject: { id: string } }[] = await (await api.get('/api/approvals/pending', { headers: await bearer(api, 'approver5') })).json();
  return {
    approvalRequestId: pending.find(request => request.subject.id === order.id)!.id,
    amount: lira.format(order.amount),
    cancel: async () => expect((await api.post(`/api/orders/${order.id}/cancel`, { headers: trader })).ok()).toBe(true)
  };
}

/** The keys of the two demo systems, which the demo publishes: an announcement system and an online shop. */
export const DEMO_KEYS = {
  announcement: 'mlas_demo_announcements_not_a_secret',
  priceChange: 'mlas_demo_price_changes_not_a_secret'
};

/**
 * A request put behind the gate the way a connected system does it, with that system's key: by default the online
 * shop's, for the demo requester. The id is the system's own and is new with each call. The test cancels the request
 * when done; one that has been decided by then is in a final state already, and the cancellation leaves it so.
 */
export async function systemRequest(
  api: APIRequestContext,
  request: { level: number; title: string; details?: Record<string, string>; requestedBy?: string; key?: string }
) {
  const id = `e2e-${randomUUID()}`;
  const headers = { Authorization: `Bearer ${request.key ?? DEMO_KEYS.priceChange}` };
  const response = await api.post('/api/requests', {
    headers,
    data: { id, level: request.level, requestedBy: request.requestedBy ?? 'requester', title: request.title, details: request.details }
  });
  expect(response.status()).toBe(201);
  const opened: { requestId: string } = await response.json();
  return {
    id,
    requestId: opened.requestId,
    cancel: async () => expect([204, 409]).toContain((await api.post(`/api/requests/${id}/cancel`, { headers })).status())
  };
}

/** Approves a request as one of the demo approvers, through the API: the second approval of a request that needs two. */
export async function approveAs(api: APIRequestContext, username: string, requestId: string): Promise<void> {
  const response = await api.post(`/api/approvals/${requestId}/approve`, { headers: await bearer(api, username) });
  expect(response.status()).toBe(204);
}

async function bearer(api: APIRequestContext, username: string): Promise<Record<string, string>> {
  const login = await api.post('/api/auth/login', { data: { username, password: 'demo' } });
  return { Authorization: `Bearer ${(await login.json()).accessToken}` };
}

/** Types into a formatted number field the way a person does, replacing what is there. */
export async function typeNumber(input: Locator, value: number | string | null): Promise<void> {
  await input.click();
  await input.press('ControlOrMeta+A');
  await input.press('Backspace');
  if (value !== null) await input.pressSequentially(String(value));
  await input.press('Tab');
}

export function pendingRow(page: Page, amount: string): Locator {
  return page.getByRole('region', { name: 'Orders awaiting approval' }).locator('tbody tr').filter({ hasText: amount });
}

export function historyRow(page: Page, amount: string): Locator {
  return page.getByRole('region', { name: 'Order history' }).locator('tbody tr').filter({ hasText: amount });
}
