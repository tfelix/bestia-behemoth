import names from 'virtual:bestia-names';
import { itemName, speciesName } from './names.ts';

/** What the app may post. A Transport needs its goods packed at a board, so it is only signed from here. */
export const POST_KINDS = ['GATHER', 'BOUNTY', 'OUTLAW', 'BODYGUARD'] as const;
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
			return 'The board refuses it. Check what you entered.';
		default:
			return null;
	}
}
