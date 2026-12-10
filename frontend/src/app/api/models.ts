import { components, operations } from './schema';

type S = components['schemas'];
/** The generated schemas mark every field optional; the backend always sends them, null where noted. */
type Sent<T> = { [K in keyof T]-?: Exclude<T[K], undefined> };

export type Role = 'TRADER' | 'REQUESTER' | 'APPROVER' | 'ADMIN';
export type OrderSide = 'BUY' | 'SELL';
export type ApprovalStatus = 'PENDING_APPROVAL' | 'APPROVED' | 'REJECTED' | 'EXPIRED' | 'CANCELLED';
/** An approved order goes on to the exchange, which executes it or not. */
export type OrderStatus = ApprovalStatus | 'EXECUTED' | 'FAILED';

export type UserProfile = Omit<Sent<S['UserProfile']>, 'approvalLevel'> & { approvalLevel: number | null };
export type UserSummary = Omit<Sent<S['UserSummary']>, 'approvalLevel'> & { approvalLevel: number | null };

/** Traders get no level, approval request id; closedAt and decideBy are null when they do not apply. */
export type OrderView = Omit<Sent<S['OrderView']>, 'level' | 'approvalRequestId' | 'decideBy' | 'closedAt' | 'side' | 'status'> & {
  side: OrderSide;
  status: OrderStatus;
  level?: number;
  approvalRequestId?: string;
  decideBy?: string;
  closedAt?: string;
};

export type VoteView = Omit<Sent<S['VoteView']>, 'reason'> & { verdict: 'APPROVE' | 'REJECT'; reason: string | null };

/** One labelled fact a request carries: the system sends them in the order they are shown. */
export type Detail = Sent<S['Detail']>;

export type ApprovalView = Omit<Sent<S['ApprovalView']>, 'subject' | 'votes' | 'eligibleApproverIds' | 'status' | 'details'> & {
  subject: { type: string; id: string };
  status: ApprovalStatus;
  details: Detail[];
  votes: VoteView[] | null;
  eligibleApproverIds: string[] | null;
};

export type ContextSignal = { code: 'RATIO_HIGH' | 'RATIO_USUAL' | 'FIRST_ON_SYMBOL_SIDE' | 'ABOVE_LARGEST' | 'SPLIT_SUSPECT'; tone: 'warn' | 'ok'; values: Record<string, unknown> };

export type RequesterContext = {
  requester: UserSummary | null;
  recent: OrderView[];
  averageAmount: number | null;
  ratio: number | null;
  otherPending: OrderView[];
  signals: ContextSignal[];
};

export type QuorumRule = { type: 'AUTO' | 'COUNT' | 'MAJORITY' | 'ALL'; approvals?: number };
export type PolicyView = { level: number; name: string; policy: { quorum: QuorumRule; timeout: string; otpRequired: boolean; smsEnabled: boolean } };
/** The rule an admin gives a level, every part each time; the rule is never AUTO, and the time limit is 60 to 86,400 seconds. */
export type PolicyChange = { quorum: QuorumRule; timeoutSeconds: number; otpRequired: boolean; smsEnabled: boolean };

/** A step of the first login: choosing a password of one's own, or linking a phone for one-time codes. */
export type SetupStep = 'PASSWORD' | 'CODE';
/** What a login, and each step of the first login, answers. setup is the step still to take; it is missing when none is left. */
export type LoginResponse = Omit<Sent<S['LoginResponse']>, 'user' | 'setup'> & { user: UserProfile; setup?: SetupStep };
/** What GET /api/config answers: demo is true while the demo data is on. */
export type ConfigResponse = Sent<S['AppConfig']>;
/** A person the login lists while the demo data is on: no id, e-mail or phone. level is null for everyone but an approver. */
export type DemoPerson = Omit<Sent<S['DemoPerson']>, 'level'> & { level: number | null };
/** What the admin's sample button answers: the name of the demo system that sent it, its title and the gate's id for it. */
export type SentSample = Sent<S['SentSample']>;
/** The caller's one-time code to use now, only with the demo data. code is null while the server accepts none, until validUntil. */
export type DemoCodeResponse = Omit<Sent<S['DemoCode']>, 'code'> & { code: string | null };
/** What a phone takes into an authenticator app: the key, in groups of four to type, and the same secret as an otpauth link. */
export type CodeSetup = Sent<S['CodeSetup']>;
export type PlaceOrder = { symbol: string; side: OrderSide; quantity: number; price: number };

export type AuditAction = NonNullable<S['AuditEntryView']['action']>;
/**
 * One value an admin change replaced; before or after is null when there was none. Mapped over the generated fields, so
 * that a field the backend renames or drops is an error where it is used.
 */
export type AuditChange = { [K in keyof Sent<S['Change']>]: K extends 'before' | 'after' ? string | null : Sent<S['Change']>[K] };
/**
 * One entry of the audit trail. Fields that do not apply to its action are null; a null actor is the engine itself.
 * Every entry carries the request's title, only the one that opens it carries its details; both are null for a request
 * recorded before titles existed.
 * A change an admin made concerns no request: its requestId is null, its actor is the admin, its subject says what was
 * changed (a user, a system or a level) and its title names it, and its changes are the values before and after, empty
 * when it has none. Every other entry has no changes (null).
 */
export type AuditEntryView = Omit<Sent<S['AuditEntryView']>, 'action' | 'requestId' | 'subject' | 'actorId' | 'level' | 'requiredApprovals' | 'eligibleApprovers' | 'deadline' | 'verdict' | 'reason' | 'title' | 'details' | 'changes'> & {
  action: AuditAction;
  requestId: string | null;
  subject: { type: string; id: string };
  actorId: string | null;
  level: number | null;
  requiredApprovals: number | null;
  eligibleApprovers: number | null;
  deadline: string | null;
  verdict: 'APPROVE' | 'REJECT' | null;
  reason: string | null;
  title: string | null;
  details: Detail[] | null;
  changes: AuditChange[] | null;
};
/** brokenAt is null while the chain is intact; lastHash is null for an empty trail. */
export type ChainCheck = Omit<Sent<S['ChainCheck']>, 'lastHash' | 'brokenAt'> & { lastHash: string | null; brokenAt: number | null };

/**
 * What the requests of one type are called, in Turkish and in English, and the connected system that sends them. Each name
 * is null when the system gave none in that language; one of the two is always there.
 */
export type RequestType = Omit<Sent<S['RequestTypeView']>, 'nameTr' | 'nameEn'> & { nameTr: string | null; nameEn: string | null };
/**
 * A requester's own request, as the requester sees it: nothing of how it is decided. What its type is called comes from
 * the request types; decideBy is there only while the request waits for approval.
 */
export type MyRequest = Omit<Sent<S['MyRequestView']>, 'decideBy' | 'status'> & {
  status: ApprovalStatus;
  decideBy?: string;
};

/**
 * A user as an admin sees them, closed or not. approvalLevel is null for everyone but approvers; ready says whether the
 * person is through their first login; demo says the account is one of the demo's own, which stays as shipped while the
 * demo data is on (the server refuses to change, close or open it).
 */
export type AdminUser = Omit<Sent<S['UserAdminView']>, 'approvalLevel'> & { approvalLevel: number | null };
/** What an admin gives to add a user. The username and the role never change after; approvalLevel is for approvers only. */
export type NewUser = S['NewUser'];
/** What an admin changes of a user: the name, e-mail address, phone number and, for an approver, the level. */
export type UserChange = S['UserChange'];
/** The user that was added, and the one-time password to hand over: shown once, and null with the demo data, where it is demo. */
export type AddedUser = Omit<Sent<S['AddedUser']>, 'user' | 'oneTimePassword'> & { user: AdminUser; oneTimePassword: string | null };
/** The new one-time password of a person: shown once. */
export type ResetPassword = Sent<S['ResetPassword']>;

/**
 * A connected system as an admin sees it, closed or not. requestTypeTr and requestTypeEn are its request type in each
 * language, null for one it has not been given (at least one is there). webhookUrl is null when the system asks for its
 * outcomes instead; demo says the system is one of the demo's own, which stays as shipped while the demo data is on.
 */
export type AdminSystem = Omit<Sent<S['SystemAdminView']>, 'webhookUrl' | 'requestTypeTr' | 'requestTypeEn'> & {
  requestTypeTr: string | null;
  requestTypeEn: string | null;
  webhookUrl: string | null;
};
/** What an admin gives to connect a system. The code never changes after; a webhook is optional and null (or missing) for none. */
export type NewSystem = Omit<S['NewSystem'], 'webhookUrl' | 'requestTypeTr' | 'requestTypeEn'> & {
  requestTypeTr: string | null;
  requestTypeEn: string | null;
  webhookUrl?: string | null;
};
/** What an admin changes of a system. A missing or null webhookUrl takes the webhook away. */
export type SystemChange = Omit<S['SystemChange'], 'webhookUrl' | 'requestTypeTr' | 'requestTypeEn'> & { requestTypeTr: string | null; requestTypeEn: string | null; webhookUrl?: string | null };
/** The system that was connected, with its key and its webhook secret: the only time either is shown. */
export type AddedSystem = Omit<Sent<S['AddedSystem']>, 'system'> & { system: AdminSystem };
/** The new key and the new webhook secret of a system: the only time either is shown. */
export type RenewedKey = Sent<S['RenewedKey']>;

/**
 * The header the admin's one-time code goes in, with the changes that ask for it: adding an approver or an admin and
 * opening the account of one again, a reset, a level's rule, connecting a system, renewing its key and opening a closed
 * one again. Read from the API document, so that a header the backend renames is an error where it is used.
 */
export type CodeHeader = keyof NonNullable<operations['changeRule']['parameters']['header']>;

/**
 * A message in the test mailbox or phone of the demo, written as it would have been sent. from and subject are null for
 * an SMS, which has neither; to is the name and address of an e-mail, or the phone number of an SMS; link is a path
 * within the web app.
 */
export type InboxMessage = Omit<Sent<S['InboxMessage']>, 'from' | 'subject'> & { from: string | null; subject: string | null };
/** How many e-mails and SMS messages the person has not read. */
export type Unread = Sent<S['Unread']>;
