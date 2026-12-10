import names from 'virtual:bestia-names';
import { itemName, speciesName } from './names.ts';

/** What the app may post. A Transport packs its goods from the bag at the board where it is posted. */
export const POST_KINDS = ['GATHER', 'TRANSPORT', 'BOUNTY', 'OUTLAW', 'BODYGUARD'] as const;
export type PostKind = (typeof POST_KINDS)[number];

export const KIND_NAMES: Record<string, string> = {
	GATHER: 'Gather',
	TRANSPORT: 'Transport',
	BOUNTY: 'Bounty',
	OUTLAW: 'Outlaw bounty',
	BODYGUARD: 'Bodyguard'
};

/** How long a commission stays on the boards, in days, as the board offers it. */
export const RUNS = [1, 3, 7];

/** A map link that opens the route planner for [bestiaId], with the point east and north (metres) as where it goes. */
export function routeLink(masterId: number, bestiaId: number, east: number, north: number, name: string): string {
	const query = new URLSearchParams({ bestia: String(bestiaId), to: `${east},${north}`, toName: name });
	return `/m/${masterId}/map?${query}`;
}

/** The point a route link names, or null when it names none. */
export function routeTarget(to: string | null): { eastMetres: number; northMetres: number } | null {
	const [east, north] = (to ?? '').split(',').map(Number);
	return to && Number.isFinite(east) && Number.isFinite(north) ? { eastMetres: east, northMetres: north } : null;
}

/** A commission's title as the game words it: the client's template with its arguments filled in. */
export function commissionTitle(key: string, args: Record<string, string>): string {
	const template = names[key] ?? key;
	return template.replace(/\{(\w+)\}/g, (whole, name: string) => (name in args ? argText(args[name]) : whole));
}

/** An argument as words: `item:iron_ore` is "Iron Ore", `species:wolf` is "Wolf", anything else stays. */
export function argText(value: string): string {
	if (value.startsWith('item:')) return itemName(value.slice('item:'.length));
	if (value.startsWith('species:')) return speciesName(value.slice('species:'.length));
	return value;
}

/** What a refused commission tells the player, by the status the api-server answered with. */
export function commissionRefusal(status: number): string | null {
	switch (status) {
		case 402:
			return 'Your bag holds too little gold for this.';
		case 409:
			return 'Somebody else was faster, or you have as many commissions open as the boards allow.';
		case 422:
			return 'The board refuses it. Check what you entered, and that your Bestia still stands at a board.';
		default:
			return null;
	}
}
