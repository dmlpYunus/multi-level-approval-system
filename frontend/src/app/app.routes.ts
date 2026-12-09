import { Routes, UrlMatcher, UrlSegment } from '@angular/router';

import { homeRedirect, roleGuard, setupGuard } from './core/auth/role.guard';
import { LoginPage } from './features/login/login.page';
import { AppShell } from './shell/app-shell';

const idOf = (segment: UrlSegment | undefined): Record<string, UrlSegment> => (segment ? { id: segment } : {});

/**
 * /approvals and /approvals/:id are one route, so going from the queue to a request keeps the desk (and its store)
 * instead of building the page again; the page reads the id as an input.
 */
export const approvalsMatcher: UrlMatcher = (segments: UrlSegment[]) =>
  segments[0]?.path === 'approvals' && segments.length <= 2
    ? { consumed: segments, posParams: idOf(segments[1]) }
    : null;

export const routes: Routes = [
  { path: '', pathMatch: 'full', canActivate: [homeRedirect], children: [] },
  { path: 'login', data: { titleKey: 'login.title' }, component: LoginPage },
  {
    path: '',
    component: AppShell,
    children: [
      { path: 'setup', data: { titleKey: 'title.setup' }, canActivate: [setupGuard], loadComponent: () => import('./features/setup/setup.page').then(m => m.SetupPage) },
      { path: 'orders', data: { titleKey: 'nav.orders' }, canActivate: [roleGuard('TRADER')], loadComponent: () => import('./features/trader/trader.page').then(m => m.TraderPage) },
      { path: 'my-requests', data: { titleKey: 'nav.myRequests' }, canActivate: [roleGuard('REQUESTER')], loadComponent: () => import('./features/requester/my-requests.page').then(m => m.MyRequestsPage) },
      { path: 'decisions', data: { titleKey: 'nav.decisions' }, canActivate: [roleGuard('APPROVER')], loadComponent: () => import('./features/approver/decided.page').then(m => m.DecidedPage) },
      { matcher: approvalsMatcher, data: { titleKey: 'nav.queue' }, canActivate: [roleGuard('APPROVER')], loadComponent: () => import('./features/approver/approvals.page').then(m => m.ApprovalsPage) },
      { path: 'admin', data: { titleKey: 'nav.adminPending' }, canActivate: [roleGuard('ADMIN')], loadComponent: () => import('./features/admin/admin-pending.page').then(m => m.AdminPendingPage) },
      { path: 'admin/users', data: { titleKey: 'nav.users' }, canActivate: [roleGuard('ADMIN')], loadComponent: () => import('./features/admin/users.page').then(m => m.UsersPage) },
      { path: 'admin/systems', data: { titleKey: 'nav.systems' }, canActivate: [roleGuard('ADMIN')], loadComponent: () => import('./features/admin/systems.page').then(m => m.SystemsPage) },
      { path: 'admin/policies', data: { titleKey: 'nav.policies' }, canActivate: [roleGuard('ADMIN')], loadComponent: () => import('./features/admin/policies.page').then(m => m.PoliciesPage) },
      { path: 'admin/audit', data: { titleKey: 'nav.audit' }, canActivate: [roleGuard('ADMIN')], loadComponent: () => import('./features/admin/audit.page').then(m => m.AuditPage) }
    ]
  },
  { path: '**', redirectTo: '' }
];
