/** Row identity for p-table, so a refresh keeps the same rows (and keyboard focus) when nothing changed. */
export const trackById = (_: number, item: { id: string }) => item.id;
export const trackByApproval = (_: number, row: { approval: { id: string } }) => row.approval.id;
export const trackByLevel = (_: number, item: { level: number }) => item.level;
export const trackBySeq = (_: number, item: { seq: number }) => item.seq;
export const trackByRequestId = (_: number, item: { requestId: string }) => item.requestId;
