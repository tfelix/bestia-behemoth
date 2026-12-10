import { ApiError } from '#lib/api/client.ts';

/** What a refused chart merge or copy says, by the status the api-server gave it. */
export function chartRefusal(error: unknown): string {
	if (!(error instanceof ApiError)) return String(error instanceof Error ? error.message : error);

	switch (error.status) {
		case 403:
			return 'Copying a chart needs Cartography Lv. 2.';
		case 404:
			return 'That chart is not in your bag any more.';
		case 422:
			return 'A copy needs one empty paper and one ink in your bag.';
		case 400:
			return 'Those charts cannot be joined.';
		default:
			return error.message;
	}
}
