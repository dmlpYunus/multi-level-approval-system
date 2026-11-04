import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { ApprovalView, AuditEntryView, ChainCheck, MyRequest, OrderView, PlaceOrder, PolicyView, RequestType, RequesterContext, UserSummary } from '../api/models';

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
  decide(id: string, verdict: 'approve' | 'reject', reason: string): Observable<void> {
    const text = reason.trim();
    return this.http.post<void>(`/api/approvals/${id}/${verdict}`, text ? { reason: text } : null);
  }

  allPending(): Observable<ApprovalView[]> {
    return this.http.get<ApprovalView[]>('/api/approvals', { params: { status: 'PENDING_APPROVAL' } });
  }
  adminReject(id: string, reason: string): Observable<void> {
    return this.http.post<void>(`/api/approvals/${id}/admin-reject`, { reason });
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

  /** What the requests of each connected system are called, and the system that sends them. */
  requestTypes(): Observable<RequestType[]> { return this.http.get<RequestType[]>('/api/request-types'); }
  /** The requester's requests: those awaiting approval, then the latest settled ones. */
  myRequests(): Observable<MyRequest[]> { return this.http.get<MyRequest[]>('/api/my-requests'); }
}
