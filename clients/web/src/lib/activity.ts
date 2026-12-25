/** A bestia's status line, from what the zone says it is doing. */
import type { Activity } from '#lib/api/model.ts';
import { itemName } from '#lib/names.ts';

const DOING: Record<string, string> = {
	CRAFTING: 'Crafting',
	MINING: 'Mining',
	GATHERING: 'Gathering',
	HAULING: 'Carrying its bag to the chest',
	BUILDING: 'Building',
	CARRYING: 'Carrying goods along its route',
	FOLLOWING: 'Following you',
	FETCHING_FOOD: 'Fetching food from the chest',
	EATING: 'Eating',
	HEALING: 'Tending its wounds',
	FIGHTING: 'Fighting',
	RETREATING: 'Retreating home',
	SHELTERING: 'Sheltering from the storm',
	RESTING_AT_HOME: 'Resting at home',
	SLEEPING: 'Sleeping',
	GUARDING: 'Guarding its area',
	NOTHING_TO_GATHER: 'Finding nothing to gather',
	CONTROLLED: 'Under your control, its orders wait',
	IDLE: 'Idle'
};

/** Why a station waits or a bestia stopped, as its pause names it. */
export const PAUSE_TEXT: Record<string, string> = {
	WORKER_AWAY: 'the worker is away',
	WORKER_OFFLINE: 'the worker is not in the world',
	BAG_FULL: 'bag full',
	STATION_OUT: 'the fire is out',
	CANNOT_CRAFT: 'cannot make the next one',
	NO_FREE_CRAFTER: 'waiting for a free crafter',
	WORKER_BUSY: 'you are working at another station',
	CHEST_FULL: 'chest full',
	NO_CHEST: 'bag full, no chest near'
};

/** Why a device such as a Mana Harvester stands still. */
export const DEVICE_PAUSE_TEXT: Record<string, string> = {
	OUTPUT_FULL: 'full: take something out and it goes on',
	NO_INPUT: 'nothing loaded to work on',
	NO_MANA: 'the land holds too little mana',
	NO_BESTIA_SLOT: 'no free bestia slot'
};

/** `WORKBENCH` as Workbench, `MINING_SHAFT` as Mining shaft. */
export function stationName(kind: string): string {
	const words = kind.toLowerCase().replaceAll('_', ' ');
	return words.charAt(0).toUpperCase() + words.slice(1);
}

export function activityText(activity: Activity): string {
	if (activity.pause) return `Paused: ${PAUSE_TEXT[activity.pause] ?? activity.pause.toLowerCase()}`;

	const doing = DOING[activity.kind] ?? activity.kind;
	const what = activity.item ? ` ${itemName(activity.item)}` : '';
	const count = activity.total != null ? ` ${activity.done ?? 0}/${activity.total}` : '';
	const where = activity.station ? ` at ${stationName(activity.station)}` : '';
	return `${doing}${what}${count}${where}`;
}
