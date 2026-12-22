/** A diary line in words, as the master reads it. */
import type { DiaryEntry } from '#lib/api/model.ts';
import { PAUSE_TEXT, stationName } from '#lib/activity.ts';
import { itemName, JOB_TEXT } from '#lib/names.ts';

/** Why work stopped, as a diary line's reason names it. */
export const STOPPED: Record<string, string> = {
	...PAUSE_TEXT,
	STATION_OUT: 'its fire went out',
	CANNOT_CRAFT: 'it could not make the next one',
	CHEST_FULL: 'the chest is full',
	NO_CHEST: 'its bag is full and there is no chest near',
	NO_ORE: 'there is no ore left in reach',
	TO_FULL: 'the end of its route takes nothing more',
	NO_ROUTE: 'a chest of its route is gone',
	GUILD_REFUSED: 'the guild storage does not take its goods'
};

/** A chest's name, or the guild storage a carrier delivers to, which the zone names by a token. */
export function placeName(place: string): string {
	return place === 'GUILD_STORAGE' ? 'guild storage' : place;
}

/** "Brought 12 Log, 3 Herb to the chest", without the bestia's name, which the page shows beside it. */
export function diaryText(line: DiaryEntry): string {
	const at = line.place ? ` at ${stationName(line.place)}` : '';
	switch (line.kind) {
		case 'NEW_ORDERS':
			return `Got new orders: ${JOB_TEXT[line.reason ?? '']?.name ?? line.reason}`;
		case 'HAULED':
		case 'DELIVERED':
			return `Brought ${goods(line.items)} to ${line.place ? placeName(line.place) : 'the chest'}`;
		case 'WORK_PAUSED':
			return `Stopped working${at}: ${STOPPED[line.reason ?? ''] ?? line.reason?.toLowerCase()}`;
		case 'QUEUE_FINISHED':
			return `Finished the queue${at}`;
		case 'BUILT':
			return line.place ? `Built the ${stationName(line.place)}` : 'Finished building';
		case 'ATTACKED':
			return 'Was attacked';
		case 'RETREATED':
			return 'Retreated home';
		case 'HELPED':
			return 'Joined a fight';
		case 'SHELTERED':
			return 'Took shelter from a storm';
		case 'OUT_OF_FOOD':
			return 'Ran out of food and waits at home';
		case 'LOW_FOOD':
			return 'Has food for about two more hours of work';
		case 'DIED':
			return 'Was killed';
		case 'LOST':
			return 'Was killed and lost for good';
		case 'EVENT_SENSED':
			return `Felt something of the ${line.reason ?? 'land'} stir near the outpost`;
		case 'FIELD_EMPTY':
			return 'Found nothing more to gather in its area';
		case 'FALLBACK_STARTED':
			return `Had no more work and turned to its other job: ${JOB_TEXT[line.reason ?? '']?.name ?? line.reason}`;
		case 'FOLLOW_NO_HOME':
			return 'Stayed where you left it: it has no work area to go to';
		default:
			return line.kind;
	}
}

/** STATE lines feed the away report; the diary lists only what happened. */
export function shownInDiary(line: DiaryEntry): boolean {
	return line.kind !== 'STATE';
}

function goods(items: Record<string, number>): string {
	return Object.entries(items)
		.map(([item, amount]) => `${amount} ${itemName(item)}`)
		.join(', ');
}
