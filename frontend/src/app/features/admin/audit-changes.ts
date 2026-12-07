import { AuditAction, AuditChange, AuditEntryView, Role } from '../../api/models';
import { I18n } from '../../core/i18n/i18n.service';
import { MessageKey } from '../../core/i18n/tr';

/**
 * What a change an admin made says on the audit trail, in the language of the screen. The record keeps the names and
 * values the backend gives it (`quorum`, `COUNT 3`, `1200`, `true`, `APPROVER`) and is not touched; this is the one
 * mapping that words them, and anything it has no words for is shown as it was recorded.
 */

/** The actions of the approval engine; every other action is a change an admin made. */
type EngineAction = 'SUBMITTED' | 'DECIDED' | 'APPROVED' | 'REJECTED' | 'EXPIRED' | 'CANCELLED';
export type AdminAction = Exclude<AuditAction, EngineAction>;

/**
 * What each thing an admin does, or an account does to itself, is called. An action the backend adds is an error here
 * until it has its text.
 */
const ACTION_TEXT: Record<AdminAction, MessageKey> = {
  USER_ADDED: 'audit.USER_ADDED',
  USER_CHANGED: 'audit.USER_CHANGED',
  USER_CLOSED: 'audit.USER_CLOSED',
  USER_REOPENED: 'audit.USER_REOPENED',
  PASSWORD_RESET: 'audit.PASSWORD_RESET',
  CODE_RESET: 'audit.CODE_RESET',
  ADMIN_CREATED: 'audit.ADMIN_CREATED',
  ADMIN_RECOVERED: 'audit.ADMIN_RECOVERED',
  PASSWORD_CHANGED: 'audit.PASSWORD_CHANGED',
  CODE_LINKED: 'audit.CODE_LINKED',
  CODE_LOCKED: 'audit.CODE_LOCKED',
  RULE_CHANGED: 'audit.RULE_CHANGED',
  SYSTEM_ADDED: 'audit.SYSTEM_ADDED',
  SYSTEM_CHANGED: 'audit.SYSTEM_CHANGED',
  SYSTEM_KEY_RENEWED: 'audit.SYSTEM_KEY_RENEWED',
  SYSTEM_CLOSED: 'audit.SYSTEM_CLOSED',
  SYSTEM_REOPENED: 'audit.SYSTEM_REOPENED'
};

/**
 * What each recorded field is called: the column of the same name where there is one (a rule's code is the column Kod), and
 * Kural for the one that has none. `name` is that of a system as well as `displayName` of a user: both are Ad.
 */
const FIELD_LABEL: Record<string, MessageKey> = {
  displayName: 'col.name', username: 'col.username', email: 'col.email', phoneNumber: 'col.phone', role: 'col.role', approvalLevel: 'col.level',
  name: 'col.name', requestType: 'col.requestType', requestTypeTr: 'col.requestTypeTr', requestTypeEn: 'col.requestTypeEn', code: 'col.code', webhookUrl: 'col.webhook',
  quorum: 'policies.rule', timeoutSeconds: 'col.timeout', otpRequired: 'col.code', smsEnabled: 'col.sms'
};

const ROLE_TEXT: Record<Role, MessageKey> = {
  TRADER: 'roleName.TRADER', REQUESTER: 'roleName.REQUESTER', APPROVER: 'roleName.APPROVER', ADMIN: 'roleName.ADMIN'
};

/** The actions that record what a thing began with: there is nothing before, so a value is not an arrow from nothing. */
const ADDED = new Set<string>(['USER_ADDED', 'SYSTEM_ADDED']);

/** A value that is missing. */
const MISSING = '–';

/** Whether an entry is a change an admin made: it concerns no request. */
export function isAdminChange(entry: Pick<AuditEntryView, 'requestId'>): boolean {
  return entry.requestId === null;
}

/** What an admin did, as `Kural değiştirildi`; the action as recorded when this screen has no words for it. */
export function adminActionText(i18n: I18n, action: string): string {
  return Object.hasOwn(ACTION_TEXT, action) ? i18n.t(ACTION_TEXT[action as AdminAction]) : action;
}

/**
 * What was changed: `Kullanıcı: Ayşe Şahin`, `Sistem: Online mağaza`, `Seviye 4`. A level is told by its number: the name
 * it is recorded with is the English one of the database. Any other kind of subject is as recorded.
 */
export function targetText(i18n: I18n, entry: Pick<AuditEntryView, 'subject' | 'title'>): string {
  const { subject, title } = entry;
  switch (subject.type) {
    case 'user': return i18n.t('audit.user', { name: title ?? subject.id });
    case 'system': return i18n.t('audit.systemTarget', { name: title ?? subject.id });
    case 'level': return i18n.t('audit.level', { level: subject.id });
    default: return `${subject.type}: ${title ?? subject.id}`;
  }
}

/**
 * What changed, as `label: before → after` for each value, joined with a semicolon, in the order the change gives them.
 * What was added is `label: value`, as it has no before. Nothing for a change that has no values.
 */
export function changesText(i18n: I18n, entry: { action: string; changes: AuditChange[] | null }): string {
  const added = ADDED.has(entry.action);
  return (entry.changes ?? []).map(change => {
    const label = Object.hasOwn(FIELD_LABEL, change.field) ? i18n.t(FIELD_LABEL[change.field]) : change.field;
    const after = valueText(i18n, change.field, change.after);
    return added && change.before === null ? `${label}: ${after}` : `${label}: ${valueText(i18n, change.field, change.before)} → ${after}`;
  }).join('; ');
}

function valueText(i18n: I18n, field: string, value: string | null): string {
  if (value === null) return MISSING;
  switch (field) {
    case 'quorum': return quorumText(i18n, value);
    case 'timeoutSeconds': return minutesText(i18n, value);
    case 'otpRequired':
    case 'smsEnabled': return value === 'true' ? i18n.t('common.yes') : value === 'false' ? i18n.t('common.no') : value;
    case 'role': return Object.hasOwn(ROLE_TEXT, value) ? i18n.t(ROLE_TEXT[value as Role]) : value;
    default: return value;
  }
}

/** `COUNT 3` as `3 onay`, `MAJORITY` as `Çoğunluk`, `ALL` as `Hepsi`, `AUTO` as the app words the rule that asks for none. */
function quorumText(i18n: I18n, value: string): string {
  const count = /^COUNT (\d+)$/.exec(value);
  if (count) return Number(count[1]) === 1 ? i18n.t('quorum.ONE') : i18n.t('quorum.COUNT', { n: Number(count[1]) });
  switch (value) {
    case 'MAJORITY': return i18n.t('policies.majority');
    case 'ALL': return i18n.t('policies.all');
    case 'AUTO': return i18n.t('quorum.AUTO');
    default: return value;
  }
}

/** Seconds as minutes, which is what the screens give a time limit in; seconds that are no whole minutes, which only a call to the server can set, as recorded. */
function minutesText(i18n: I18n, value: string): string {
  const seconds = /^\d+$/.test(value) ? Number(value) : NaN;
  return seconds % 60 === 0 ? i18n.t('common.minutes', { n: seconds / 60 }) : value;
}
