/** The GM screens: what a GM may use, and the words for the bug reports and the refusals they meet. */
import { ApiError, call, getJson, sendJson } from '#lib/api/client.ts';
import type { BugReportDetail, BugReportPage, GmAccess } from '#lib/api/model.ts';

export const GM_REPORTS = '/v1/web-client/gm/bug-reports';

export const gmAccess = () => getJson<GmAccess>('/v1/web-client/gm/access');

export const isAnyGm = (access: GmAccess) => access.kick || access.ban || access.bugReports || access.gameLog;

export const bugReports = (page: number) => getJson<BugReportPage>(`${GM_REPORTS}?page=${page}`);

export const bugReport = (id: number) => getJson<BugReportDetail>(`${GM_REPORTS}/${id}`);

export const banSender = (id: number) => sendJson<BugReportDetail>('POST', `${GM_REPORTS}/${id}/ban-sender`, {});

/** Kick or ban an account. [hours] null bans for good; it is ignored for a kick. */
export async function actOnAccount(action: 'kick' | 'ban', accountId: number, note: string, hours: number | null): Promise<void> {
	const body = action === 'ban' ? { note, durationHours: hours } : { note };
	const response = await call(`/v1/web-client/gm/accounts/${accountId}/${action}`, {
		method: 'POST',
		headers: { 'Content-Type': 'application/json' },
		body: JSON.stringify(body)
	});
	if (!response.ok) throw new ApiError(response.status, refusal(response.status));
}

/** Why a GM action was refused, in words for the GM. */
export function refusal(status: number): string {
	switch (status) {
		case 400:
			return 'The note is empty or too long, or the duration is out of range.';
		case 403:
			return 'You may not do this to that account. A GM cannot act against another GM.';
		case 404:
			return 'There is no such account.';
		case 502:
		case 504:
			return 'The login server did not confirm. It may or may not have happened; check, then try again.';
		case 503:
			return 'The login server is not running.';
		default:
			return `Something went wrong (${status}).`;
	}
}

const KIND: Record<string, string> = { MANUAL: 'Written by the player', CRASH: 'Crash' };

export const kindLabel = (kind: string) => KIND[kind] ?? kind.toLowerCase();

const STATUS: Record<string, string> = {
	PENDING: 'waiting to be published',
	SENT: 'published',
	FAILED: 'could not be published',
	SHADOWED: 'dropped, sender banned'
};

export const statusLabel = (status: string) => STATUS[status] ?? status.toLowerCase();

/** The number of hours in a ban field, null for "for good"; undefined when the text is not a duration. */
export function banHours(text: string): number | null | undefined {
	const trimmed = text.trim();
	if (trimmed === '') return null;
	const hours = Number(trimmed);
	return Number.isInteger(hours) && hours >= 1 && hours <= 24 * 365 * 10 ? hours : undefined;
}
