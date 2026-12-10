import { randomUUID } from 'node:crypto';

import AxeBuilder from '@axe-core/playwright';
import { test as base, expect, type APIRequestContext, type Browser, type Locator, type Page } from '@playwright/test';

export { expect };

/** WCAG 2.2 level A and AA rules that axe can check, one line per failing rule. */
export async function violations(page: Page): Promise<string[]> {
  const result = await new AxeBuilder({ page }).withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa']).analyze();
  return result.violations.map(v => `${v.id} (${v.impact}): ${v.nodes.map(n => n.target.join(' ')).join(', ')}`);
}

export type Role = 'trader' | 'requester' | 'approver' | 'admin';

/** Every page of the application after login, with the role that sees it. */
export const DESKS: [Role, string][] = [
  ['trader', '/orders'],
  ['requester', '/my-requests'],
  ['approver', '/approvals'],
  ['approver', '/decisions'],
  ['admin', '/admin'],
  ['admin', '/admin/users'],
  ['admin', '/admin/systems'],
  ['admin', '/admin/policies'],
  ['admin', '/admin/audit']
];

/** Opens one of {@link DESKS} and waits until its data is on screen. */
export async function openDesk(page: Page, role: Role, path: string): Promise<void> {
  await logIn(page, role);
  await page.goto(path);
  await expect(page.locator('tbody tr, .rows li, .empty').first()).toBeVisible();
}

/** The two tabs of the login page: the traders and the requesters, and the approvers by level from high to low with the admins after them. */
export const LOGIN_TABS = { users: 'Users', staff: 'Approvers and admins' } as const;

/** The demo person of each role: the tab of the login page they are on, their name and the page they land on. */
const DEMO: Record<Role, { tab: string; name: string; home: RegExp }> = {
  trader: { tab: LOGIN_TABS.users, name: 'Deniz Yılmaz', home: /\/orders$/ },
  requester: { tab: LOGIN_TABS.users, name: 'Ayşe Şahin', home: /\/my-requests$/ },
  approver: { tab: LOGIN_TABS.staff, name: 'Elif Demir', home: /\/approvals$/ },
  admin: { tab: LOGIN_TABS.staff, name: 'Umut Aydın', home: /\/admin$/ }
};

/**
 * Opens the login page on one of its {@link LOGIN_TABS} and returns the list of that tab once people are in it: the page
 * asks the server for them after it has loaded. Each person is a button named by their name, role and an approver's level
 * ("Elif Demir, Approver, level 5").
 */
export async function loginTab(page: Page, tab: string): Promise<Locator> {
  await page.goto('/login');
  await page.getByRole('tab', { name: tab, exact: true }).click();
  const list = page.getByRole('tabpanel', { name: tab, exact: true });
  await expect(list.getByRole('button').first()).toBeVisible();
  return list;
}

/**
 * The name of a person's row on the login page: their name, then what they are ("Approver, level 5"), or anything after
 * the name when that is left out. The name stands on a line of its own, so Chrome reads the comma after it with a space
 * before it ("Elif Demir , Approver, level 5"), and the name allows for that space.
 */
export function personRow(name: string, what?: string): RegExp {
  const escape = (text: string) => text.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
  return new RegExp(`^${escape(name)} ?, ${what === undefined ? '' : `${escape(what)}$`}`);
}

/** Logs in as the role's demo person the way a reviewer would: their tab of the login page, then their row. */
export async function logIn(page: Page, role: Role): Promise<void> {
  const list = await loginTab(page, DEMO[role].tab);
  await list.getByRole('button', { name: personRow(DEMO[role].name) }).click();
  await expect(page).toHaveURL(DEMO[role].home);
}

/**
 * Logs in with the form, with a username and the demo password: as a person who is none of the four of {@link logIn},
 * such as one of the other demo approvers, or a user an admin added. The caller says where that person lands.
 */
export async function logInAs(page: Page, username: string): Promise<void> {
  await page.goto('/login');
  await submitLogin(page, username);
}

/**
 * Fills in the login form that is on screen, with the username and the demo password, and sends it. For a page that was
 * sent to the login with a `next` in its address (a link followed while nobody was logged in), which {@link logInAs} would
 * lose by opening the login page afresh.
 */
export async function submitLogin(page: Page, username: string): Promise<void> {
  await page.getByLabel('Username', { exact: true }).fill(username);
  await page.getByLabel('Password', { exact: true }).fill('demo');
  await page.getByRole('button', { name: 'Log in', exact: true }).click();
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
 * Opens a request from the approver's queue or the admin's pending requests, with the button of its row, and returns once
 * it is the one on screen. Until then the first request of the list is open, as a sample request of the demo systems
 * usually is, and its spread is taken away and the picked one's drawn a moment after the click: a field filled in or a
 * button pressed in that moment would be the first request's, and the test's work would go with it.
 */
export async function pickRequest(button: Locator): Promise<void> {
  await button.click();
  await expect(button).toHaveAttribute('aria-current', 'true');
}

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
 * The test cancels it when done. A test that decides the order itself cancels it only if it still waits: one that has
 * been decided is in a final state already, and the cancellation leaves it so.
 */
export async function pendingOrder(
  api: APIRequestContext,
  order: { symbol: string; side: 'BUY' | 'SELL'; quantity: number; price: number } = { symbol: 'SISE', side: 'BUY', quantity: quantity(10, 98), price: 101.25 }
) {
  const trader = await bearer(api, 'trader');
  const response = await api.post('/api/orders', { headers: trader, data: order });
  expect(response.status()).toBe(201);
  const placed: { id: string; amount: number } = await response.json();
  const pending: { id: string; subject: { id: string } }[] = await (await api.get('/api/approvals/pending', { headers: await bearer(api, 'approver5') })).json();
  const cancelling = () => api.post(`/api/orders/${placed.id}/cancel`, { headers: trader });
  return {
    approvalRequestId: pending.find(request => request.subject.id === placed.id)!.id,
    amount: lira.format(placed.amount),
    cancel: async () => expect((await cancelling()).ok()).toBe(true),
    cancelIfWaiting: async () => expect([204, 409]).toContain((await cancelling()).status())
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

/**
 * A request of the demo's announcement system at {@code level}, with a title of its own, which the test cancels when done
 * as it does one from {@link systemRequest}. Levels 4 and 5 ask for the approver's one-time code with an approval.
 */
export async function announcement(api: APIRequestContext, level: number) {
  const title = `Bakım duyurusu ${quantity(100_000, 999_999)}`;
  return { ...(await systemRequest(api, { level, title, key: DEMO_KEYS.announcement })), title };
}

/** What {@link announcement} gives back. */
export type Announcement = Awaited<ReturnType<typeof announcement>>;

/**
 * The titles of the sample requests each demo system sends, in the order it sends them: the announcement system's for the
 * demo requester, the online shop's for requester2.
 */
export const SAMPLES = {
  announcement: ['Planlı bakım duyurusu', 'Yeni sürüm duyurusu', 'Hizmet kesintisi duyurusu'],
  priceChange: ['Hafta sonu kampanyası', 'Sezon sonu indirimi']
};

/** The key of each demo system, by the code it files its requests under. */
const DEMO_SYSTEMS: Record<string, string> = { announcement: DEMO_KEYS.announcement, 'price-change': DEMO_KEYS.priceChange };

/** A request as the gate gives it, with the system and the system's own id behind it. */
type GateRequest = { subject: { type: string; id: string } };

/**
 * What waits under the two demo systems, as an admin sees it, and the way to cancel it, as each system does, with its key
 * and its own id. It logs the admin in once, here, and keeps that token: the login of an approver or an admin has each demo
 * system that has nothing pending send a sample request, so a test that must know what was sent logs in no more than it
 * means to.
 */
export async function demoSystems(api: APIRequestContext) {
  const headers = await bearer(api, 'admin');
  const cancelled = async (subject: GateRequest['subject']) => {
    const key = { Authorization: `Bearer ${DEMO_SYSTEMS[subject.type]}` };
    expect([204, 409]).toContain((await api.post(`/api/requests/${encodeURIComponent(subject.id)}/cancel`, { headers: key })).status());
  };
  const pending = async (): Promise<GateRequest[]> => {
    const answer = await api.get('/api/approvals', { headers, params: { status: 'PENDING_APPROVAL' } });
    expect(answer.status()).toBe(200);
    return (await answer.json() as GateRequest[]).filter(request => Object.hasOwn(DEMO_SYSTEMS, request.subject.type));
  };
  return {
    /** Cancels a request of one of the two by the gate's id. One that has been decided is final already, and stays so. */
    cancel: async (requestId: string) => {
      const answer = await api.get(`/api/approvals/${requestId}`, { headers });
      expect(answer.status()).toBe(200);
      await cancelled((await answer.json() as GateRequest).subject);
    },
    /** Cancels every request that waits under the two. */
    cancelPending: async () => {
      for (const request of await pending()) await cancelled(request.subject);
    }
  };
}

/**
 * Proves that the live stream of the page is open, for a test that waits for a toast. A toast comes only from a live event:
 * a list that loads again shows none, and a stream that connects late only resyncs the lists, so an event that was sent
 * before the stream was open is lost. A request posted before that moment never shows its toast, and the test would fail
 * for nothing the product did wrong.
 *
 * The proof is a probe, a level-4 announcement posted once the list is on screen and loaded. Its row can show in {@code list}
 * (the region of the page that lists requests) only through the stream, as the event or as the resync when the stream
 * connects, and the server has the stream by then. (The page loads its lists every ten seconds while the stream is down,
 * which could show the row too, but only in the instant before a stream that is about to connect.) The probe is returned,
 * and the test cancels it with its other requests (see {@link cleanUp}). It is a request like any other: eligible approvers
 * are shown a toast for it too, so a test finds its own toast by its title. A probe whose row never shows is cancelled here,
 * and the test fails with that.
 */
export async function liveStreamOpen(api: APIRequestContext, list: Locator): Promise<Announcement> {
  // a row that came with the page's own load would prove nothing, so the list is loaded first
  await expect(list.locator('tbody tr, .rows li, .empty').first()).toBeVisible();
  const probe = await announcement(api, 4);
  try {
    await expect(list.locator('tbody tr, .rows li').filter({ hasText: probe.title })).toBeVisible();
  } catch (failure) {
    await probe.cancel().catch(() => undefined);
    throw failure;
  }
  return probe;
}

/**
 * Runs every clean-up step of a test's `finally`, one after the other, and throws the first failure once all have run: a step
 * that throws neither skips the rest nor goes unseen. A step may return nothing, for a request that the test never got to
 * post (`() => sent?.cancel()`).
 */
export async function cleanUp(...steps: (() => unknown)[]): Promise<void> {
  const failures: unknown[] = [];
  for (const step of steps) {
    try {
      await step();
    } catch (failure) {
      failures.push(failure);
    }
  }
  if (failures.length) throw failures[0];
}

/** The status and the JSON body of an answer that {@link nextAnswer} read. */
export type Answer<T> = { status: number; body: T };

/**
 * Readies the answer to the page's next `method` request to `path`, for the test to read once the page has sent it; the
 * page gets the answer as it would anyway. It is read on its way to the page, not from Chrome's record of the response:
 * Angular's fetch-based HTTP client aborts each request once it has read the answer, and Chrome may then count the request
 * as cancelled and keep no body of it, so that `response.json()` fails now and then.
 */
export async function nextAnswer<T>(page: Page, path: string, method: string): Promise<() => Promise<Answer<T>>> {
  let read!: (answer: Answer<T>) => void;
  let failed!: (failure: unknown) => void;
  const answer = new Promise<Answer<T>>((resolve, reject) => { read = resolve; failed = reject; });
  // a failure that the test never asks for, as it failed before, is not reported again as an unhandled rejection
  answer.catch(() => undefined);
  await page.route(url => url.pathname === path, async route => {
    if (route.request().method() !== method) return route.fallback();
    try {
      const response = await route.fetch();
      await route.fulfill({ response });
      read({ status: response.status(), body: await response.json() as T });
    } catch (failure) {
      failed(failure);
    }
  });
  return () => answer;
}

/**
 * The longest a test waits for a code: a code step lasts 30 s, and a person who has used the codes of this step and of
 * the next one is given none until the step turns, so a step and some slack. That is longer than the 30 s Playwright
 * gives a test by default: a test that may wait needs a test timeout above it, as codes.spec.ts sets.
 */
const NEXT_CODE_WAIT_MS = 35_000;

/**
 * Approves a request as one of the demo approvers, through the API: an approval after the one a test gives on screen, such
 * as the second of a request at level 3, or the second and the third of one at level 4 or 5, which need three (approver5b
 * and approver5c are the other two at level 5). A request at a level that asks for a one-time code is approved with the
 * approver's current demo code, which the demo gives to its owner alone. An approver who has used the codes of this step
 * and of the next is waited for until the step turns (up to {@link NEXT_CODE_WAIT_MS}), so a test that may call this needs
 * a test timeout above that, as codes.spec.ts sets.
 */
export async function approveAs(api: APIRequestContext, username: string, requestId: string): Promise<void> {
  const headers = await bearer(api, username);
  const found = await api.get(`/api/approvals/${requestId}`, { headers });
  expect(found.status()).toBe(200);
  const request: { otpRequired: boolean } = await found.json();
  const data = request.otpRequired ? { code: await demoCode(api, username, headers) } : undefined;
  const response = await api.post(`/api/approvals/${requestId}/approve`, { headers, data });
  expect(response.status()).toBe(204);
}

/**
 * The demo code of the approver the headers belong to, which the server accepts now. An approver who has used the codes
 * of this step and of the next one is given none until the step turns, so this asks again until there is one, for up to
 * {@link NEXT_CODE_WAIT_MS}. Only that is waited for: an answer that is not a 200 (a 404 for a person with no linked code,
 * a 401) throws, which ends {@code expect.poll} at once, with the approver and the status in its message.
 */
async function demoCode(api: APIRequestContext, username: string, headers: Record<string, string>): Promise<string> {
  let code = '';
  await expect.poll(async () => {
    const answer = await api.get('/api/auth/code/demo', { headers });
    expect(answer.status(), `the demo code of ${username} was answered with ${answer.status()}`).toBe(200);
    code = (await answer.json()).code ?? '';
    return code;
  }, { timeout: NEXT_CODE_WAIT_MS }).toMatch(/^\d{6}$/);
  return code;
}

/**
 * The code the demo shows beside a code field (`Demo code: 482 913`), as the six digits to type, once the screen has one
 * to show. A person who has used the codes of this step and of the next one is told the next is coming, and this waits for
 * it, up to {@link NEXT_CODE_WAIT_MS}: a test that may call this needs a test timeout above that, as codes.spec.ts sets.
 */
export async function shownCode(field: Locator): Promise<string> {
  const hint = field.getByText(/Demo code: \d{3} \d{3}/);
  await expect(hint).toBeVisible({ timeout: NEXT_CODE_WAIT_MS });
  return (await hint.innerText()).replace(/\D/g, '');
}

/**
 * Types the admin's code into the code field in {@code scope}, a form or the question of a row, as the demo shows it beside
 * the field: the changes of an admin that ask for it are adding an approver or an admin and opening the account of one
 * again, a reset, a level's rule, connecting a system, opening a closed system again and renewing its key. It waits for a code as {@link shownCode} does,
 * so a test that calls it needs a test timeout above {@link NEXT_CODE_WAIT_MS}.
 */
export async function typeShownCode(scope: Locator): Promise<void> {
  await scope.getByLabel('One-time code').fill(await shownCode(scope));
}

/**
 * Opens a request at the demo approver and presses Approve, so that the one-time code field stands on screen with the
 * demo's code beside it, for the accessibility and the phone check of that step. The request is one at level 4 or 5, see
 * {@link announcement}, and the test cancels it. This returns once the step has finished fading in: it comes in half
 * transparent, and axe reads the contrast of what is half transparent while it does.
 */
export async function openCodeField(page: Page, requestId: string): Promise<void> {
  await logIn(page, 'approver');
  await page.goto(`/approvals/${requestId}`);
  const panel = page.locator('g-decision-panel');
  await panel.getByRole('button', { name: 'Approve', exact: true }).click();
  await expect(panel.getByLabel('One-time code')).toBeVisible();
  await expect(panel.locator('g-code-field .demo')).toBeVisible();
  await expect(panel.getByRole('group')).toHaveCSS('opacity', '1');
}

/** A code that is wrong for the same person: the digits of the one shown, each one on. */
export function wrongCode(code: string): string {
  return [...code].map(digit => (Number(digit) + 1) % 10).join('');
}

/**
 * An admin bypasses a request, through the API, with their own demo code and a reason: the admin's alert goes to every other
 * admin. As {@link approveAs} does, this waits up to {@link NEXT_CODE_WAIT_MS} for a code when the admin has used the codes of
 * this step and of the next one, so a test that may call it needs a test timeout above that, as codes.spec.ts sets.
 */
export async function bypassAs(api: APIRequestContext, username: string, requestId: string, reason: string): Promise<void> {
  const headers = await bearer(api, username);
  const response = await api.post(`/api/approvals/${requestId}/bypass`, { headers, data: { reason, code: await demoCode(api, username, headers) } });
  expect(response.status()).toBe(204);
}

/**
 * The headers of a change the demo admin makes through the API that asks for the admin's one-time code (adding an approver
 * or an admin and opening the account of one again, a reset, a level's rule, connecting a system and renewing its key):
 * {@code headers}, the admin's bearer, with their current demo code. As {@link approveAs} does, this waits up to
 * {@link NEXT_CODE_WAIT_MS} for a code when the admin has used the codes of this step and of the next one, so a test that
 * may call it needs a test timeout above that, as codes.spec.ts sets.
 */
async function withAdminCode(api: APIRequestContext, headers: Record<string, string>): Promise<Record<string, string>> {
  return { ...headers, 'X-One-Time-Code': await demoCode(api, 'admin', headers) };
}

/**
 * Adds an admin through the API, as the demo admin, with the admin's code: a second one, for a test that needs somebody who
 * is told what the first one does. In the demo the new admin logs in at once with the password demo ({@link logInAs}) and
 * their code is ready. The test closes them in a `finally`, with {@link closeUser}. It waits for a code as
 * {@link withAdminCode} does.
 */
export async function addAdmin(api: APIRequestContext, username: string): Promise<void> {
  const headers = await withAdminCode(api, await bearer(api, 'admin'));
  const response = await api.post('/api/admin/users', {
    headers,
    data: { displayName: `Test Admin ${username}`, username, email: `${username}@example.com`, phoneNumber: '+905551234567', role: 'ADMIN' }
  });
  expect(response.status()).toBe(201);
}

/**
 * Opens the test mailbox from the bar and returns its drawer, once the drawer has finished sliding in: it comes in half
 * transparent, and axe reads the contrast of what is half transparent while it does. The bar's envelope has the number of
 * unread e-mails in its name, so it is found by the start of that name.
 */
export async function openMailbox(page: Page): Promise<Locator> {
  await page.getByRole('button', { name: /^Mailbox/ }).click();
  return settled(page.getByRole('dialog', { name: 'Mailbox' }));
}

/** Opens the test phone from the bar and returns its drawer, once it has finished sliding in, as {@link openMailbox} does. */
export async function openPhone(page: Page): Promise<Locator> {
  await page.getByRole('button', { name: /^Phone/ }).click();
  return settled(page.getByRole('dialog', { name: 'Phone' }));
}

async function settled(drawer: Locator): Promise<Locator> {
  await expect(drawer).toBeVisible();
  await expect(drawer).toHaveCSS('opacity', '1');
  return drawer;
}

/**
 * The header of a demo user signed in through the API. A refused sign-in fails the test here, under the user's name,
 * rather than at the next request, which would go out without a token and be refused for a reason that hides this one.
 */
export async function bearer(api: APIRequestContext, username: string): Promise<Record<string, string>> {
  const login = await api.post('/api/auth/login', { data: { username, password: 'demo' } });
  expect(login.ok(), `${username} could not sign in: ${login.status()} ${await login.text()}`).toBe(true);
  return { Authorization: `Bearer ${(await login.json()).accessToken}` };
}

/**
 * Adds a trader or a requester, through the API, with the name given (a name of forty characters, say): neither needs the
 * admin's code. The test closes them in a `finally`, with {@link closeUser}.
 */
export async function addUser(api: APIRequestContext, username: string, displayName: string, role: 'TRADER' | 'REQUESTER'): Promise<void> {
  const response = await api.post('/api/admin/users', {
    headers: await bearer(api, 'admin'),
    data: { displayName, username, email: `${username}@example.com`, phoneNumber: '+905551234567', role }
  });
  expect(response.status()).toBe(201);
}

/**
 * Closes a user an admin added, through the API, so that a test leaves nobody behind who could be asked to approve the
 * next request. A user who was never added, because the test stopped before it, is nothing to close.
 */
export async function closeUser(api: APIRequestContext, username: string): Promise<void> {
  const headers = await bearer(api, 'admin');
  const users: { id: string; username: string }[] = await (await api.get('/api/admin/users', { headers })).json();
  const added = users.find(user => user.username === username);
  if (added) expect((await api.post(`/api/admin/users/${added.id}/close`, { headers })).status()).toBe(204);
}

/** Closes a system an admin connected, by its code, through the API: it keeps the code, but its key is refused. A system that was never connected is nothing to close. */
export async function closeSystem(api: APIRequestContext, code: string): Promise<void> {
  const headers = await bearer(api, 'admin');
  const systems: { id: string; code: string }[] = await (await api.get('/api/admin/systems', { headers })).json();
  const connected = systems.find(system => system.code === code);
  if (connected) expect((await api.post(`/api/admin/systems/${connected.id}/close`, { headers })).status()).toBe(204);
}

/**
 * The rule of a level as the API gives it now, in whole minutes, a way to change how many approvals it needs through the
 * API, and the way to put it back as it was: for a test that changes a rule, on screen or through the API, and must leave
 * it as it found it, whatever its assertions say. Saving the rule a level has already records nothing, so putting back a rule that did not
 * change adds nothing to the audit trail. A rule applies to every request that comes while it is changed, and the tests run
 * one at a time (`workers: 1`), so no other test sends one meanwhile; the caller sees to the demo's sample requests. Each
 * save takes the admin's code, which it waits for as {@link withAdminCode} does.
 *
 * "As it was" is as it is when this is called. A run that a test timeout killed, when `finally` cannot run, leaves the
 * rule changed, and the next run takes the changed rule for the original and puts that back. If a run was killed so, put
 * the level back to the demo's seed (level 3 is 2 approvals, 30 minutes, no code, no SMS; level 5 is all of its approvers,
 * 10 minutes, a code and SMS) on the Level rules screen as an admin, or start a fresh stack.
 */
export async function ruleOf(api: APIRequestContext, level: number) {
  const headers = await bearer(api, 'admin');
  const rules: { level: number; policy: { quorum: object; timeout: string; otpRequired: boolean; smsEnabled: boolean } }[] = await (await api.get('/api/policies', { headers })).json();
  const { quorum, timeout, otpRequired, smsEnabled } = rules.find(rule => rule.level === level)!.policy;
  const [hours, minutes, seconds] = /^PT(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)S)?$/.exec(timeout)!.slice(1).map(part => Number(part ?? 0));
  const timeoutSeconds = hours * 3600 + minutes * 60 + seconds;
  const save = async (rule: { quorum: object }) => {
    const data = { quorum: rule.quorum, timeoutSeconds, otpRequired, smsEnabled };
    expect((await api.put(`/api/admin/policies/${level}`, { headers: await withAdminCode(api, headers), data })).status()).toBe(200);
  };
  return {
    minutes: timeoutSeconds / 60,
    /** Has the level ask for {@code approvals} approvals, with the rest of its rule as it is. */
    requireApprovals: (approvals: number) => save({ quorum: { type: 'COUNT', approvals } }),
    restore: () => save({ quorum })
  };
}

/** Types into a formatted number field the way a person does, replacing what is there. */
export async function typeNumber(input: Locator, value: number | string | null): Promise<void> {
  await input.click();
  await input.press('ControlOrMeta+A');
  await input.press('Backspace');
  if (value !== null) await input.pressSequentially(String(value));
  await input.press('Tab');
}

/** The trader's row of an order that waits for approval. Two orders can have the same amount, so the row is told by its symbol too. */
export function pendingRow(page: Page, symbol: string, amount: string): Locator {
  return page.getByRole('region', { name: 'Orders awaiting approval' }).locator('tbody tr').filter({ hasText: symbol }).filter({ hasText: amount });
}

/** The trader's row of an order in the history, told by its symbol and its amount, as {@link pendingRow} is. */
export function historyRow(page: Page, symbol: string, amount: string): Locator {
  return page.getByRole('region', { name: 'Order history' }).locator('tbody tr').filter({ hasText: symbol }).filter({ hasText: amount });
}
