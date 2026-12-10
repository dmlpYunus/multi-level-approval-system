import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import {
  AddedSystem, AddedUser, AdminSystem, AdminUser, ApprovalView, AuditEntryView, ChainCheck, CodeHeader, CodeSetup, ConfigResponse, DemoCodeResponse,
  DemoPerson, InboxMessage, LoginResponse, MyRequest, NewSystem, NewUser, OrderView, PlaceOrder, PolicyChange, PolicyView, RenewedKey,
  RequestType, RequesterContext, ResetPassword, SentSample, SystemChange, Unread, UserChange, UserSummary
} from '../api/models';
import { Lang } from './format/money';

/** The header the admin's one-time code goes in. */
const CODE_HEADER: CodeHeader = 'X-One-Time-Code';

/** The most requests a list of one status holds: the server answers with no more (`GET /api/approvals?status=`). */
export const LIST_LIMIT = 200;

/** Every backend call the screens make, typed by the models generated from the OpenAPI document. */
@Injectable({ providedIn: 'root' })
export class Api {
  private readonly http = inject(HttpClient);

  myOrders(): Observable<OrderView[]> { return this.http.get<OrderView[]>('/api/orders'); }
  order(id: string): Observable<OrderView> { return this.http.get<OrderView>(`/api/orders/${id}`); }
  placeOrder(order: PlaceOrder): Observable<OrderView> { return this.http.post<OrderView>('/api/orders', order); }
  cancelOrder(id: string): Observable<void> { return this.http.post<void>(`/api/orders/${id}/cancel`, null); }
  requesterContext(orderId: string): Observable<RequesterContext> {
    return this.http.get<RequesterContext>(`/api/orders/${orderId}/requester-context`);
  }

  pendingForMe(): Observable<ApprovalView[]> { return this.http.get<ApprovalView[]>('/api/approvals/pending'); }
  approval(id: string): Observable<ApprovalView> { return this.http.get<ApprovalView>(`/api/approvals/${id}`); }
  decidedSince(since: Date): Observable<ApprovalView[]> {
    return this.http.get<ApprovalView[]>('/api/approvals/decided', { params: { since: since.toISOString() } });
  }
  /** Approving at a level that asks for a code takes the approver's one-time code (six digits); rejecting never asks for one. */
  decide(id: string, verdict: 'approve' | 'reject', reason: string, code?: string): Observable<void> {
    const text = reason.trim();
    const body: { reason?: string; code?: string } = {};
    if (text) body.reason = text;
    if (code) body.code = code;
    return this.http.post<void>(`/api/approvals/${id}/${verdict}`, text || code ? body : null);
  }

  /** Every pending request, at most {@link LIST_LIMIT} of them: the most urgent, the closest deadline first. */
  allPending(): Observable<ApprovalView[]> {
    return this.http.get<ApprovalView[]>('/api/approvals', { params: { status: 'PENDING_APPROVAL' } });
  }
  adminReject(id: string, reason: string): Observable<void> {
    return this.http.post<void>(`/api/approvals/${id}/admin-reject`, { reason });
  }
  /** An admin approves alone: the reason and the admin's one-time code are both needed. */
  bypass(id: string, reason: string, code: string): Observable<void> {
    return this.http.post<void>(`/api/approvals/${id}/bypass`, { reason, code });
  }

  /** The latest entries, or those before {@code before}, the latest first. */
  audit(before?: number): Observable<AuditEntryView[]> {
    return this.http.get<AuditEntryView[]>('/api/audit', { params: before ? { before } : {} });
  }
  /** Every entry about one request, the earliest first. */
  auditOf(requestId: string): Observable<AuditEntryView[]> {
    return this.http.get<AuditEntryView[]>('/api/audit', { params: { requestId } });
  }
  auditCheck(): Observable<ChainCheck> { return this.http.get<ChainCheck>('/api/audit/check'); }

  users(): Observable<UserSummary[]> { return this.http.get<UserSummary[]>('/api/users'); }
  policies(): Observable<PolicyView[]> { return this.http.get<PolicyView[]>('/api/policies'); }
  /** The rule of one level, in full: every part is given each time, with the admin's one-time code. */
  changePolicy(level: number, change: PolicyChange, code: string): Observable<PolicyView> {
    return this.http.put<PolicyView>(`/api/admin/policies/${level}`, change, Api.withCode(code));
  }

  /** How the installation runs. Open to everyone, so it can be asked before anyone has logged in. */
  config(): Observable<ConfigResponse> { return this.http.get<ConfigResponse>('/api/config'); }
  /** The caller's one-time code to use now, for the demo, which has no phone to read it from. Exists only with the demo data. */
  demoCode(): Observable<DemoCodeResponse> { return this.http.get<DemoCodeResponse>('/api/auth/code/demo'); }
  /** The people the login offers with one click, in the order to show them. Open to everyone, and exists only with the demo data. */
  demoPeople(): Observable<DemoPerson[]> { return this.http.get<DemoPerson[]>('/api/demo/users'); }

  /** The first login. Each answer is a login's: the token to go on with, and the step that is next, if any. */
  changePassword(current: string, password: string): Observable<LoginResponse> {
    return this.http.post<LoginResponse>('/api/auth/password', { current, password });
  }
  /** The key to take into an authenticator app. Shown this once; each call makes a new one. */
  codeSetup(): Observable<CodeSetup> { return this.http.post<CodeSetup>('/api/auth/code/setup', null); }
  confirmCode(code: string): Observable<LoginResponse> {
    return this.http.post<LoginResponse>('/api/auth/code/confirm', { code });
  }

  /** Every user, closed ones too, by name. */
  adminUsers(): Observable<AdminUser[]> { return this.http.get<AdminUser[]>('/api/admin/users'); }
  /**
   * The answer holds the one-time password of the new user, shown this once. Adding an approver or an admin takes the
   * admin's one-time code; adding anyone else takes none.
   */
  addUser(user: NewUser, code?: string): Observable<AddedUser> {
    return this.http.post<AddedUser>('/api/admin/users', user, Api.withCode(code));
  }
  changeUser(id: string, change: UserChange): Observable<AdminUser> {
    return this.http.put<AdminUser>(`/api/admin/users/${id}`, change);
  }
  /** The demo only: has a demo system send one of its sample requests. A 409 says none could be sent. */
  sendSampleRequest(): Observable<SentSample> { return this.http.post<SentSample>('/api/admin/sample-requests', null); }
  closeUser(id: string): Observable<void> { return this.http.post<void>(`/api/admin/users/${id}/close`, null); }
  /** Opening the account of an approver or an admin again takes the admin's one-time code; anyone else's takes none. */
  reopenUser(id: string, code?: string): Observable<void> {
    return this.http.post<void>(`/api/admin/users/${id}/reopen`, null, Api.withCode(code));
  }
  /** Without the demo data, with the admin's one-time code. The answer holds the new one-time password, shown this once. */
  resetPassword(id: string, code: string): Observable<ResetPassword> {
    return this.http.post<ResetPassword>(`/api/admin/users/${id}/reset-password`, null, Api.withCode(code));
  }
  /** Without the demo data, with the admin's one-time code: the person links a phone again at their next login. */
  resetCode(id: string, code: string): Observable<void> {
    return this.http.post<void>(`/api/admin/users/${id}/reset-code`, null, Api.withCode(code));
  }

  /** Every connected system, closed ones too, by name. */
  adminSystems(): Observable<AdminSystem[]> { return this.http.get<AdminSystem[]>('/api/admin/systems'); }
  /**
   * With the admin's one-time code. The answer holds the system's key and webhook secret, shown this once. A blank
   * webhook address is sent as null: the server refuses an empty one.
   */
  addSystem(system: NewSystem, code: string): Observable<AddedSystem> {
    return this.http.post<AddedSystem>('/api/admin/systems', { ...system, webhookUrl: Api.address(system.webhookUrl) }, Api.withCode(code));
  }
  /** Every part is given each time: a blank webhook address takes the system's webhook away. */
  changeSystem(id: string, change: SystemChange): Observable<AdminSystem> {
    return this.http.put<AdminSystem>(`/api/admin/systems/${id}`, { ...change, webhookUrl: Api.address(change.webhookUrl) });
  }
  /** With the admin's one-time code. The answer holds the new key and webhook secret, shown this once. */
  renewKey(id: string, code: string): Observable<RenewedKey> {
    return this.http.post<RenewedKey>(`/api/admin/systems/${id}/renew-key`, null, Api.withCode(code));
  }
  closeSystem(id: string): Observable<void> { return this.http.post<void>(`/api/admin/systems/${id}/close`, null); }
  /** With the admin's one-time code: the key the system has is accepted again. */
  reopenSystem(id: string, code: string): Observable<void> {
    return this.http.post<void>(`/api/admin/systems/${id}/reopen`, null, Api.withCode(code));
  }

  /** What the requests of each connected system are called, and the system that sends them. */
  requestTypes(): Observable<RequestType[]> { return this.http.get<RequestType[]>('/api/request-types'); }
  /** The requester's requests: those awaiting approval, then the latest settled ones. */
  myRequests(): Observable<MyRequest[]> { return this.http.get<MyRequest[]>('/api/my-requests'); }

  /**
   * The caller's own e-mails or SMS messages, the newest 50 first, written in the language of the screen with the deadline in
   * its time zone (an IANA id, such as Europe/Istanbul). Exists only with the demo data, for approvers and admins.
   */
  inbox(channel: 'email' | 'sms', lang: Lang, zone: string): Observable<InboxMessage[]> {
    return this.http.get<InboxMessage[]>(`/api/inbox/${channel}`, { params: { lang, zone } });
  }
  /** How many e-mails and SMS messages the caller has not read. */
  unread(): Observable<Unread> { return this.http.get<Unread>('/api/inbox/unread'); }
  readEmail(id: string): Observable<void> { return this.http.post<void>(`/api/inbox/email/${id}/read`, null); }
  /** The phone shows every SMS at once, so opening it reads them all. */
  readSms(): Observable<void> { return this.http.post<void>('/api/inbox/sms/read', null); }

  /** A webhook address as the server takes it: the address, or null for none. */
  private static address(url?: string | null): string | null {
    return url?.trim() || null;
  }

  /** The admin's one-time code in its header, where there is one; no header where there is none. */
  private static withCode(code?: string): { headers?: Record<CodeHeader, string> } {
    return code ? { headers: { [CODE_HEADER]: code } } : {};
  }
}
